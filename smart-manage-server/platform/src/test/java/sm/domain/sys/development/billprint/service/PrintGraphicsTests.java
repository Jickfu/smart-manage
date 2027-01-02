package sm.domain.sys.development.billprint.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillProjection;
import sm.domain.sys.development.billprint.contract.PrintTemplate;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PrintGraphicsTests {
    private static final String ORDER = "demo.procurement.purchase_order";
    private static final String NUMBER = "PO-20261225-0038";
    private static final String SUPPLIER = "甲方材料有限公司";
    private static final BillDescriptor.Field FIELD = new BillDescriptor.Field("headSupplier", "supplier", "供应商", "REFERENCE", null, "supplier",
            List.of(), false, false, null, null, null, null);
    private static final BillDescriptor SOURCE = new BillDescriptor(ORDER, "采购订单", 1, "METADATA", List.of(FIELD), List.of(), List.of(BillDescriptor.Operation.READ));

    private static PrintTemplate template(String bars, String qr, String logo) {
        return new PrintTemplate("demo.procurement.order_print", "采购订单", ORDER, 1,
                "BILL", true, true, "A4", false, 12, 10, 24, "采购订单", "收货人签字", "内部", true, true, false, true, true, List.of(FIELD.id()), null, List.of(), null, List.of(), Map.of(), bars, qr, logo);
    }

    private static String png(int width, int height) throws Exception {
        var buffer = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "PNG", buffer);
        return Base64.getEncoder().encodeToString(buffer.toByteArray());
    }

    private static PrintDocument print(PrintTemplate template, String name) {
        var header = new BillPage.Item(1, 1, NUMBER, LocalDate.of(2026, 12, 25), "B");
        var data = new BillDocument.Data(Map.of("supplier", "27"), Map.of("supplier", List.of(new BillDocument.Reference(27, null, name))));
        var projected = new BillProjection.Result(SOURCE, List.of(new BillDocument(header, data, Map.of())));
        return PrintDocument.bills(template, projected);
    }

    @Test
    void graphicsRoundTripAndOldTemplatesRemainUnchanged() throws Exception {
        var mapper = JsonMapper.builder().build();
        var original = template(null, null, null);
        String plain = mapper.writeValueAsString(original);
        assertThat(plain).doesNotContain("barcodeField", "qrField", "logoPng");
        assertThat(mapper.readValue(plain, PrintTemplate.class)).isEqualTo(original);
        var decorated = template("$number", FIELD.id(), png(64, 28));
        PrintStore.validate(decorated, SOURCE, null);
        assertThat(mapper.readValue(mapper.writeValueAsString(decorated), PrintTemplate.class).bind(decorated.key(), ORDER, 1)).isEqualTo(decorated);
        assertThat(print(decorated, SUPPLIER).lines().getFirst().codes()).isEqualTo(new PrintGraphics.Codes(NUMBER, SUPPLIER));
        assertThat(PrintDocument.sample(decorated, SOURCE, List.of()).lines().getFirst().codes().qr()).isEqualTo("DEMO-000001");
    }

    @Test
    void hiddenValuesExternalImagesAndExcessiveDimensionsAreRejected() throws Exception {
        assertThatThrownBy(() -> PrintStore.validate(template("hidden", null, null), SOURCE, null)).isInstanceOf(BizException.class).hasMessageContaining("已选");
        assertThatThrownBy(() -> print(template("$number", FIELD.id(), null), null)).isInstanceOf(BizException.class).hasMessageContaining("引用");
        assertThatThrownBy(() -> print(template(FIELD.id(), null, null), SUPPLIER)).isInstanceOf(BizException.class).hasMessageContaining("ASCII");
        assertThatThrownBy(() -> print(template(null, FIELD.id(), null), SUPPLIER.repeat(16))).isInstanceOf(BizException.class).hasMessageContaining("256");
        for (String input : List.of("https://invalid.example/logo.png", "A".repeat(45000), png(513, 1), png(1, 257))) {
            assertThatThrownBy(() -> PrintStore.validate(template(null, null, input), SOURCE, null)).isInstanceOf(BizException.class);
        }
    }

    @Test
    void scansRenderedPdfAndEmbedsLogo() throws Exception {
        var path = System.getProperty("sm.print.testFont", "C:/Windows/Fonts/NotoSansSC-VF.ttf");
        assumeTrue(Files.isRegularFile(Path.of(path)));
        var pdf = new PdfLayout(new MockEnvironment().withProperty(PdfLayout.PROPERTY, path));
        byte[] bytes = pdf.render(print(template("$number", FIELD.id(), png(64, 28)), SUPPLIER));
        try (var result = Loader.loadPDF(bytes)) {
            assertThat(result.getPage(0).getResources().getXObjectNames()).isNotEmpty();
            // 从最终整页像素反解，不直接使用绘图前生成的矩阵。
            BufferedImage page = new PDFRenderer(result).renderImageWithDPI(0, 180);
            int width = page.getWidth();
            int height = page.getHeight();
            var bitmap = new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(width, height, page.getRGB(0, 0, width, height, null, 0, width))));
            assertThat(read(bitmap, BarcodeFormat.CODE_128)).isEqualTo(NUMBER);
            assertThat(read(bitmap, BarcodeFormat.QR_CODE)).isEqualTo(SUPPLIER);
        }
    }

    private static String read(BinaryBitmap bitmap, BarcodeFormat format) throws Exception {
        return new MultiFormatReader().decode(bitmap, Map.of(DecodeHintType.TRY_HARDER, true, DecodeHintType.POSSIBLE_FORMATS, List.of(format))).getText();
    }
}
