package sm.domain.sys.development.billprint.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.function.Function;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import org.apache.pdfbox.pdmodel.PDPageContentStream;

import sm.domain.sys.development.billprint.contract.PrintTemplate;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billprint.service.PrintStore.check;

/** 标识图只允许模板内嵌 PNG。条码和二维码只编码授权后的显示值，绝不把值作为资源地址读取。 */
final class PrintGraphics {
    private static final int MAX_BYTES = 32 * 1024;
    private static final float QR_SIZE = 86;
    private static final float BAR_HEIGHT = 42;
    private static final float GAP = 8;

    private PrintGraphics() {
    }

    static void validate(PrintTemplate template) {
        for (String id : new String[]{template.barcodeField(), template.qrField()}) {
            check(id == null || !template.report() && ("$number".equals(id) || template.head().contains(id)), "条码和二维码仅可绑定单据编号或已选的单头字段");
        }
        if (template.logoPng() != null) {
            logo(template.logoPng());
        }
    }

    static BufferedImage logo(String encoded) {
        check(encoded.length() <= (MAX_BYTES + 2) / 3 * 4, "页眉图片不能超过 32 KiB");
        try {
            byte[] bytes = Base64.getDecoder().decode(encoded);
            check(bytes.length <= MAX_BYTES && bytes.length >= 45 && Base64.getEncoder().encodeToString(bytes).equals(encoded), "请上传不超过 32 KiB 的 PNG 图片");
            // 只接受单帧文件。控制块不应携带后续帧或在结束块后附带其他数据。
            var chunks = ByteBuffer.wrap(bytes);
            chunks.position(8);
            boolean finished = false;
            while (chunks.remaining() >= 12) {
                int length = chunks.getInt();
                int type = chunks.getInt();
                check(length >= 0 && length <= chunks.remaining() - 4 && type != 0x6163544c, "请上传静态 PNG 图片");
                chunks.position(chunks.position() + length + 4);
                if (type == 0x49454e44) {
                    finished = length == 0 && !chunks.hasRemaining();
                    break;
                }
            }
            check(finished, "PNG 文件无效");
            // 固定 PNG 读取器，忽略元数据。先查像素边界再申请位图，不经过临时文件或任意 ImageIO 格式探测。
            try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
                check(input.readLong() == 0x89504E470D0A1A0AL, "请上传 PNG 图片");
                input.seek(0);
                var reader = ImageIO.getImageReadersByFormatName("PNG").next();
                try {
                    reader.setInput(input, true, true);
                    int width = reader.getWidth(0);
                    int height = reader.getHeight(0);
                    check(width > 0 && height > 0 && width <= 512 && height <= 256, "页眉图片不能超过 512 × 256 像素");
                    return reader.read(0);
                } finally {
                    reader.dispose();
                }
            }
        } catch (IOException | IllegalArgumentException failure) {
            throw new BizException(ResultEnum.PARAM_ERROR, "页眉图片无效，请上传有效的 PNG 文件");
        }
    }

    record Codes(String barcode, String qr) {
    }

    static Codes codes(PrintTemplate template, Function<String, String> lookup) {
        if (template.barcodeField() == null && template.qrField() == null) {
            return null;
        }
        String barcode = template.barcodeField() == null ? null : lookup.apply(template.barcodeField());
        String qr = template.qrField() == null ? null : lookup.apply(template.qrField());
        check(template.barcodeField() == null || barcode != null && !barcode.isBlank() && barcode.matches("[ -~]{1,40}"),
                "条码字段应为 1 至 40 个可打印 ASCII 字符，请检查对应单据或改用二维码");
        check(template.qrField() == null || qr != null && !qr.isBlank() && qr.getBytes(StandardCharsets.UTF_8).length <= 256,
                "二维码字段不能为空，按 UTF-8 编码后至多 256 字节");
        return new Codes(barcode, qr);
    }

    /** 条码最小模块宽 0.25 毫米，窄纸无法并列时分行，仍随对应单号整体分页。 */
    static Symbols layout(Codes codes, float width) {
        if (codes == null) {
            return null;
        }
        try {
            var writer = new MultiFormatWriter();
            BitMatrix bars = codes.barcode() == null ? null : writer.encode(codes.barcode(), BarcodeFormat.CODE_128, 0, 1, Map.of(EncodeHintType.MARGIN, 24));
            BitMatrix qr = codes.qr() == null
                    ? null
                    : writer.encode(codes.qr(), BarcodeFormat.QR_CODE, 0, 0,
                            Map.of(EncodeHintType.CHARACTER_SET, "UTF-8", EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M, EncodeHintType.MARGIN, 4));
            float minimum = bars == null ? 0 : bars.getWidth() * .72f;
            check(minimum <= width, "条码过宽，请缩短字段内容或改用横向纸张");
            boolean stacked = qr != null && minimum + QR_SIZE + GAP > width;
            float space = qr == null || stacked ? width : width - QR_SIZE - GAP;
            float barWidth = bars == null ? 0 : Math.min(bars.getWidth() * 1.25f, space);
            return new Symbols(bars, qr, barWidth, stacked);
        } catch (WriterException | IllegalArgumentException failure) {
            throw new BizException(ResultEnum.PARAM_ERROR, "无法生成条码或二维码，请核对字段内容");
        }
    }

    record Symbols(BitMatrix bars, BitMatrix qr, float barWidth, boolean stacked) {
        float height() {
            return GAP + (qr == null ? BAR_HEIGHT : QR_SIZE) + (stacked ? BAR_HEIGHT + GAP : 0);
        }

        void paint(PDPageContentStream stream, float left, float top, float width) throws IOException {
            stream.saveGraphicsState();
            stream.setNonStrokingColor(0f, 0f, 0f);
            float middle = (qr != null && !stacked ? QR_SIZE : BAR_HEIGHT) / 2;
            if (bars != null) {
                draw(stream, bars, left, top - GAP / 2 - middle + BAR_HEIGHT / 2, barWidth, BAR_HEIGHT);
            }
            if (qr != null) {
                draw(stream, qr, left + width - QR_SIZE, top - GAP / 2 - (stacked ? BAR_HEIGHT + GAP : 0), QR_SIZE, QR_SIZE);
            }
            stream.restoreGraphicsState();
        }
    }

    /** 同一行连续黑格合并成矩形，保留四周静区，避免缩放位图造成边缘模糊。 */
    private static void draw(PDPageContentStream stream, BitMatrix bits, float left, float top, float width, float height) throws IOException {
        float cellWidth = width / bits.getWidth();
        float cellHeight = height / bits.getHeight();
        for (int row = 0; row < bits.getHeight(); row++) {
            int column = 0;
            while (column < bits.getWidth()) {
                int first = column;
                while (column < bits.getWidth() && bits.get(column, row)) {
                    column++;
                }
                if (first < column) {
                    stream.addRect(left + first * cellWidth, top - (row + 1) * cellHeight, (column - first) * cellWidth, cellHeight);
                }
                column++;
            }
        }
        stream.fill();
    }
}
