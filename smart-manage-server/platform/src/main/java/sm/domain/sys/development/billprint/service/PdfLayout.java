package sm.domain.sys.development.billprint.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billprint.contract.PrintTemplate;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 使用真实字形宽度断行，PDF 嵌入本次用到的字形。每个请求独占文档和字体对象。 */
@Component
class PdfLayout {
    static final String PROPERTY = "smart-manage.domain.sys.development.print.font";
    private final Environment environment;

    PdfLayout(Environment environment) {
        this.environment = environment;
    }

    Path font() {
        String configured = environment.getProperty(PROPERTY);
        var candidates = configured == null || configured.isBlank()
                ? List.of(Path.of("C:/Windows/Fonts/NotoSansSC-VF.ttf"),
                        Path.of("/usr/share/fonts/truetype/noto/NotoSansSC-Regular.ttf"), Path.of("/usr/share/fonts/truetype/wqy/wqy-zenhei.ttf"))
                : List.of(Path.of(configured));
        return candidates.stream().filter(Files::isRegularFile).findFirst().orElseThrow(() -> new BizException(ResultEnum.CONFIG_ERROR, "请在 " + PROPERTY + " 配置允许嵌入的中文 TTF 字体"));
    }

    byte[] render(PrintDocument source) {
        try (var pdf = new PDDocument(); var output = new ByteArrayOutputStream()) {
            var loaded = PDType0Font.load(pdf, font().toFile());
            try (var writer = new Writer(source.template(), pdf, loaded)) {
                writer.write(source.lines());
            }
            pdf.save(output);
            PrintStore.check(output.size() <= 20 * 1024 * 1024, "输出超过 20 MiB，请减少单据或明细");
            return output.toByteArray();
        } catch (IllegalArgumentException failure) {
            throw new BizException(ResultEnum.PARAM_ERROR, "当前打印字体缺少所需字形，请核对文字或切换中文字体", failure);
        } catch (IOException failure) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "无法生成 PDF，请检查服务端中文字体和版式", failure);
        }
    }

    private static final class Writer implements AutoCloseable {
        private final PrintTemplate template;
        private final PDDocument pdf;
        private final PDType0Font font;
        private final PDImageXObject logo;
        private final PDRectangle paper;
        private final float margin;
        private final float bottom;
        private final int size;
        private final float width;
        private float cursor;
        private PDPageContentStream stream;
        private int pageRows;
        private String pageUnit;
        private String metric;
        private java.math.BigDecimal pageAmount;
        private boolean mixed;

        Writer(PrintTemplate template, PDDocument pdf, PDType0Font font) throws IOException {
            // 只写入已解码的像素，跨页复用一个对象，不将上传文件元数据带入 PDF。
            logo = template.logoPng() == null ? null : LosslessFactory.createFromImage(pdf, PrintGraphics.logo(template.logoPng()));
            this.template = template;
            this.pdf = pdf;
            this.font = font;
            var base = "A5".equals(template.paper()) ? PDRectangle.A5 : PDRectangle.A4;
            paper = template.landscape() ? new PDRectangle(base.getHeight(), base.getWidth()) : base;
            margin = template.margin() * 72f / 25.4f;
            size = template.fontSize();
            width = paper.getWidth() - 2 * margin;
            bottom = margin + size + 12 + (template.subtotal() ? size + 5 : 0);
        }

        /** 只计实际绘制的明细，重复表头、子表、组小计和总计都不参与页小计。不同单位只显示行数。 */
        private void account(PrintDocument.Line row) {
            if (!template.subtotal() || row.unit() == null) {
                return;
            }
            pageRows++;
            mixed |= pageUnit != null && !pageUnit.equals(row.unit());
            metric = row.metric();
            pageUnit = row.unit();
            if (row.value() != null) {
                var amount = new java.math.BigDecimal(row.value());
                pageAmount = pageAmount == null ? amount : pageAmount.add(amount);
            }
        }

        private void pageTotal() throws IOException {
            if (pageRows > 0) {
                String text = "本页小计    " + pageRows + " 行";
                if (!mixed && pageAmount != null) {
                    text += "    " + metric + "    " + pageAmount.toPlainString() + " " + pageUnit;
                }
                float fontSize = Math.min(size, width * 1000f / font.getStringWidth(text));
                PrintStore.check(fontSize >= 7, "页小计超宽，请使用横向纸张或缩短字段名称");
                draw(text, margin, margin + size + 5, fontSize);
            }
            pageRows = 0;
            pageUnit = null;
            pageAmount = null;
            mixed = false;
        }

        private void page() throws IOException {
            pageTotal();
            close();
            PrintStore.check(pdf.getNumberOfPages() < 200, "打印超过 200 页，请缩小范围");
            var page = new PDPage(paper);
            pdf.addPage(page);
            stream = new PDPageContentStream(pdf, page);
            cursor = paper.getHeight() - margin;
            stream.setNonStrokingColor(.12f, .16f, .22f);
            String title = template.title().isBlank() ? template.name() : template.title();
            float titleWidth = width;
            float titleHeight = size + 14;
            if (logo != null) {
                float scale = Math.min(92f / logo.getWidth(), 30f / logo.getHeight());
                float logoWidth = logo.getWidth() * scale;
                float logoHeight = logo.getHeight() * scale;
                titleWidth -= logoWidth + 8;
                titleHeight = Math.max(titleHeight, logoHeight + 6);
                stream.drawImage(logo, margin + width - logoWidth, cursor - logoHeight, logoWidth, logoHeight);
            }
            PrintStore.check(font.getStringWidth(title) * (size + 4) / 1000 <= titleWidth, "打印标题超宽，请缩短或改用横向");
            draw(title, margin, cursor - size - 4, size + 4);
            cursor -= titleHeight;
            stream.setStrokingColor(.65f, .69f, .75f);
            stream.moveTo(margin, cursor);
            stream.lineTo(margin + width, cursor);
            stream.stroke();
            cursor -= 6;
            String footer = template.footer() + "    第 " + pdf.getNumberOfPages() + " 页";
            PrintStore.check(font.getStringWidth(footer) * size / 1000 <= width, "打印页脚超宽，请缩短文字");
            draw(footer, margin, margin, size);
        }

        private void draw(String value, float left, float baseline, float fontSize) throws IOException {
            // 可变中文字体嵌入时可能取最细字重。轻描边保留印刷可读性，独立图形状态避免改变表格线。
            stream.saveGraphicsState();
            stream.setLineWidth(fontSize * .022f);
            stream.setStrokingColor(.1f, .14f, .19f);
            stream.beginText();
            stream.setRenderingMode(RenderingMode.FILL_STROKE);
            stream.setFont(font, fontSize);
            stream.newLineAtOffset(left, baseline);
            stream.showText(value);
            stream.endText();
            stream.restoreGraphicsState();
        }

        private List<String> wrap(String text, float available) throws IOException {
            var rows = new ArrayList<String>();
            var buffer = new StringBuilder();
            float used = 0;
            for (int offset = 0; offset < text.length();) {
                int character = text.codePointAt(offset);
                offset += Character.charCount(character);
                if (character == '\r') {
                    continue;
                }
                if (character == '\n') {
                    rows.add(buffer.toString());
                    buffer.setLength(0);
                    used = 0;
                    continue;
                }
                String glyph = Character.isISOControl(character) ? " " : Character.toString(character);
                float next = font.getStringWidth(glyph) * size / 1000;
                PrintStore.check(next <= available, "列宽不足，请减少输出列、减小字号或使用横向纸张");
                if (used + next > available) {
                    rows.add(buffer.toString());
                    buffer.setLength(0);
                    used = 0;
                }
                buffer.append(glyph);
                used += next;
                PrintStore.check(rows.size() < 100, "单行超过整页高度，请缩短文字或减少列数");
            }
            rows.add(buffer.toString());
            return rows;
        }

        private record Band(List<List<String>> cells, float height, List<Float> widths, float indent) {
        }

        private Band measure(List<String> texts, float indent) throws IOException {
            var keys = indent > 0 ? template.children() : template.columns();
            boolean weighted = texts.size() == keys.size() && !template.widths().isEmpty();
            // 明细报表首列固定为单据编号，给长编号预留一列宽度，避免在横向纸张上折成两行。
            boolean widerNumber = template.report() && texts.size() > 1;
            int total = weighted ? keys.stream().mapToInt(key -> template.widths().getOrDefault(key, 1)).sum() : texts.size() + (widerNumber ? 1 : 0);
            var widths = new ArrayList<Float>();
            var cells = new ArrayList<List<String>>();
            float height = template.rowHeight();
            for (String value : texts) {
                int weight = weighted ? template.widths().getOrDefault(keys.get(widths.size()), 1) : 1;
                if (widerNumber && widths.isEmpty()) {
                    weight++;
                }
                float span = (width - indent) * weight / total;
                widths.add(span);
                var lines = wrap(value, span - 8);
                height = Math.max(height, lines.size() * (size + 3) + 6);
                cells.add(lines);
            }
            return new Band(cells, height, widths, indent);
        }

        private void paint(Band band, boolean emphasized) throws IOException {
            float left = margin + band.indent();
            int index = 0;
            for (var cell : band.cells()) {
                float span = band.widths().get(index++);
                stream.setNonStrokingColor(emphasized ? .91f : 1f, emphasized ? .94f : 1f, emphasized ? .97f : 1f);
                stream.addRect(left, cursor - band.height(), span, band.height());
                stream.fillAndStroke();
                stream.setNonStrokingColor(.1f, .14f, .19f);
                float baseline = cursor - size - 4;
                for (String line : cell) {
                    draw(line, left + 4, baseline, size);
                    baseline -= size + 3;
                }
                left += span;
            }
            cursor -= band.height();
        }

        void write(List<PrintDocument.Line> rows) throws IOException {
            page();
            List<String> previous = List.of();
            for (int index = 0; index < rows.size(); index++) {
                var row = rows.get(index);
                var body = measure(row.cells(), row.indent());
                var labels = row.labels().isEmpty() ? null : measure(row.labels(), row.indent());
                boolean first = labels != null && !row.labels().equals(previous);
                var symbols = PrintGraphics.layout(row.codes(), width);
                float bodyHeight = body.height() + (symbols == null ? 0 : symbols.height());
                float required = bodyHeight + (first ? labels.height() : 0);
                // 物料行保留首条子表，组尾保留最后一条明细和小计。
                if (index + 1 < rows.size()) {
                    var next = rows.get(index + 1);
                    if (!next.breakBefore() && (row.keepNext() || !row.highlighted() && next.highlighted())) {
                        required += measure(next.cells(), next.indent()).height();
                        if (!next.labels().isEmpty() && !next.labels().equals(row.labels())) {
                            required += measure(next.labels(), next.indent()).height();
                        }
                    }
                }
                if (row.breakBefore() || cursor - required < bottom) {
                    page();
                    first = labels != null && (first || template.repeatHeader());
                }
                PrintStore.check(cursor - bodyHeight - (first ? labels.height() : 0) >= bottom, "单行超过整页可用高度，请缩短文字或减少列数");
                if (first) {
                    paint(labels, true);
                }
                paint(body, row.highlighted());
                if (symbols != null) {
                    symbols.paint(stream, margin, cursor, width);
                    cursor -= symbols.height();
                }
                account(row);
                previous = row.labels();
            }
            pageTotal();
        }

        @Override
        public void close() throws IOException {
            if (stream != null) {
                if (!template.watermark().isBlank()) {
                    // 表格有底色，在表格后以低透明度叠印，满页明细也能看见水印。
                    var state = new org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState();
                    state.setNonStrokingAlphaConstant(.16f);
                    state.setStrokingAlphaConstant(.16f);
                    stream.setGraphicsStateParameters(state);
                    stream.setNonStrokingColor(.23f, .32f, .45f);
                    float length = font.getStringWidth(template.watermark()) / 1000;
                    float fontSize = Math.min(26, width / length);
                    draw(template.watermark(), margin + (width - length * fontSize) / 2, paper.getHeight() / 2, fontSize);
                }
                stream.close();
                stream = null;
            }
        }
    }
}
