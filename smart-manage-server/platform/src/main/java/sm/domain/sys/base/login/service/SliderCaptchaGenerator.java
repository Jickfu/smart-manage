package sm.domain.sys.base.login.service;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

import javax.imageio.ImageIO;

import org.springframework.stereotype.Component;

import sm.domain.sys.base.login.model.vo.CaptchaChallengeVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 使用随应用发布的背景绘制拼图。共享原图只读，每次请求单独创建绘图表面。 */
@Component
class SliderCaptchaGenerator {
    static final int WIDTH = 600;
    static final int HEIGHT = 360;
    static final int PIECE_WIDTH = 110;
    private static final int MARGIN = 10;
    private static final int MIN_SPACING = PIECE_WIDTH + MARGIN;

    private final SecureRandom random = new SecureRandom();
    private final List<BufferedImage> backgrounds = List.of(
            load("mountain-lake.jpg"), load("autumn-forest.jpg"), load("coastal-cliffs.jpg"), load("tea-hills.jpg"));

    Generated generate() {
        BufferedImage source = backgrounds.get(random.nextInt(backgrounds.size()));
        int top = random.nextInt(MARGIN, HEIGHT - PIECE_WIDTH - MARGIN);
        return render(source, layout(top));
    }

    Layout layout(int top) {
        // 在扣除最小间距的区间内取两点，再将右侧点平移，保证两个缺口和起始拼块互不遮挡。
        int limit = WIDTH - PIECE_WIDTH - MARGIN - MIN_SPACING;
        int first = random.nextInt(MIN_SPACING, limit);
        int second = random.nextInt(MIN_SPACING, limit);
        int left = Math.min(first, second);
        int right = Math.max(first, second) + MIN_SPACING;
        boolean targetOnLeft = random.nextBoolean();

        // 四位分别表示上、右、下、左的凹凸方向。翻转相邻两边，横向和纵向各有一处明显差异。
        int inset = random.nextInt(20, 24);
        int directions = random.nextInt(16);
        int side = random.nextInt(4);
        int adjacent = (side + 1) % 4;
        int decoyDirections = directions ^ (1 << side) ^ (1 << adjacent);
        return new Layout(targetOnLeft ? left : right, targetOnLeft ? right : left,
                outline(top, inset, directions), outline(top, inset, decoyDirections));
    }

    static Generated render(BufferedImage source, Layout layout) {
        BufferedImage piece = new BufferedImage(PIECE_WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        BufferedImage background = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D tile = piece.createGraphics();
        Graphics2D scene = background.createGraphics();
        try {
            // 先生成抗锯齿遮罩，再用原图覆盖遮罩内的像素，保留轮廓边缘的半透明度。
            tile.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            tile.setColor(Color.WHITE);
            tile.fill(layout.target());
            tile.setComposite(AlphaComposite.SrcIn);
            tile.drawImage(source, -layout.targetLeft(), 0, null);
            tile.setComposite(AlphaComposite.SrcOver);
            tile.setStroke(new BasicStroke(2.5f));
            tile.setColor(new Color(255, 255, 255, 230));
            tile.draw(layout.target());

            scene.drawImage(source, 0, 0, null);
            scene.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            scene.setStroke(new BasicStroke(2f));
            drawGap(scene, layout.targetLeft(), layout.target());
            drawGap(scene, layout.decoyLeft(), layout.decoy());
        } finally {
            tile.dispose();
            scene.dispose();
        }

        var challenge = new CaptchaChallengeVO();
        challenge.setBackgroundImage(encode(background, "jpeg"));
        challenge.setTemplateImage(encode(piece, "png"));
        challenge.setBackgroundImageWidth(WIDTH);
        challenge.setBackgroundImageHeight(HEIGHT);
        challenge.setTemplateImageWidth(PIECE_WIDTH);
        challenge.setTemplateImageHeight(HEIGHT);
        return new Generated(challenge, layout.targetLeft());
    }

    private static void drawGap(Graphics2D scene, int left, Shape outline) {
        Shape gap = AffineTransform.getTranslateInstance(left, 0).createTransformedShape(outline);
        scene.setColor(new Color(9, 22, 38, 153));
        scene.fill(gap);
        scene.setColor(new Color(255, 255, 255, 185));
        scene.draw(gap);
    }

    private Shape outline(int top, int inset, int directions) {
        // 将一条带圆角和凹凸的边依次旋转四次。各边共用圆角端点，曲线独立随机。
        int radius = random.nextInt(6, 10);
        int center = PIECE_WIDTH / 2;
        int end = PIECE_WIDTH - inset;
        var path = new Path2D.Double();
        for (int side = 0; side < 4; side++) {
            int middle = center + random.nextInt(-3, 4);
            int depth = random.nextInt(13, 17) * ((directions & (1 << side)) == 0 ? 1 : -1);
            var edge = new Path2D.Double();
            edge.moveTo(inset + radius, inset);
            edge.lineTo(middle - 10, inset);
            edge.curveTo(middle - 4, inset, middle - 18, inset + depth, middle, inset + depth);
            edge.curveTo(middle + 18, inset + depth, middle + 4, inset, middle + 10, inset);
            edge.lineTo(end - radius, inset);
            edge.quadTo(end, inset, end, inset + radius);
            var rotation = AffineTransform.getQuadrantRotateInstance(side, center, center);
            path.append(edge.getPathIterator(rotation), true);
        }
        path.closePath();
        return AffineTransform.getTranslateInstance(0, top).createTransformedShape(path);
    }

    private static BufferedImage load(String name) {
        try (InputStream input = SliderCaptchaGenerator.class.getResourceAsStream("/captcha/backgrounds/" + name)) {
            BufferedImage image = input == null ? null : ImageIO.read(input);
            if (image == null || image.getWidth() != WIDTH || image.getHeight() != HEIGHT) {
                throw new IllegalStateException("滑块背景缺失或尺寸不符：" + name);
            }
            return image;
        } catch (IOException exception) {
            throw new IllegalStateException("滑块背景读取失败：" + name, exception);
        }
    }

    private static String encode(BufferedImage image, String format) {
        var output = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(image, format, output)) {
                throw new BizException(ResultEnum.SERVER_ERROR, "验证码生成失败");
            }
            return "data:image/" + format + ";base64," + Base64.getEncoder().encodeToString(output.toByteArray());
        } catch (IOException exception) {
            throw new BizException(ResultEnum.SERVER_ERROR, "验证码生成失败", exception);
        }
    }

    /** 两个缺口的布局仅用于本次绘图，不进入挑战响应或缓存。 */
    record Layout(int targetLeft, int decoyLeft, Shape target, Shape decoy) {
    }

    record Generated(CaptchaChallengeVO challenge, int targetLeft) {
    }
}
