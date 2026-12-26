package sm.domain.sys.base.login.service;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.List;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static sm.domain.sys.base.login.service.SliderCaptchaGenerator.HEIGHT;
import static sm.domain.sys.base.login.service.SliderCaptchaGenerator.PIECE_WIDTH;
import static sm.domain.sys.base.login.service.SliderCaptchaGenerator.WIDTH;

class SliderCaptchaGeneratorTests {
    @Test
    void gapsStayClearOfEachOtherAndDifferOnTwoAdjacentSides() {
        var generator = new SliderCaptchaGenerator();
        int center = PIECE_WIDTH / 2;
        for (int top = 10; top < HEIGHT - PIECE_WIDTH - 10; top += 3) {
            var layout = generator.layout(top);
            assertTrue(Math.min(layout.targetLeft(), layout.decoyLeft()) >= PIECE_WIDTH + 10);
            assertTrue(Math.max(layout.targetLeft(), layout.decoyLeft()) + PIECE_WIDTH <= WIDTH - 10);
            assertTrue(Math.abs(layout.targetLeft() - layout.decoyLeft()) >= PIECE_WIDTH + 10);

            // 在每条边的凹凸中部取样，左右边和上下边各有且仅有一边方向相反。
            int row = top + center;
            assertNotEquals(differsAt(layout, center - 34, row), differsAt(layout, center + 34, row));
            assertNotEquals(differsAt(layout, center, row - 34), differsAt(layout, center, row + 34));
        }
    }

    private static boolean differsAt(SliderCaptchaGenerator.Layout layout, int column, int row) {
        return layout.target().contains(column, row) != layout.decoy().contains(column, row);
    }

    @ParameterizedTest
    @CsvSource({"160, 400", "400, 160"})
    void rendersBothGapsButOnlyTheMatchingPositionIsAccepted(int targetLeft, int decoyLeft) throws IOException {
        // 白底便于区分缺口阴影和未绘制区域，不依赖实际图库的明暗和 JPEG 精确色值。
        var source = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        var graphics = source.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, WIDTH, HEIGHT);
        } finally {
            graphics.dispose();
        }
        var shapes = new SliderCaptchaGenerator().layout(100);
        var layout = new SliderCaptchaGenerator.Layout(targetLeft, decoyLeft, shapes.target(), shapes.decoy());
        var generated = SliderCaptchaGenerator.render(source, layout);
        var background = decode(generated.challenge().getBackgroundImage(), "jpeg");
        var piece = decode(generated.challenge().getTemplateImage(), "png");
        int center = PIECE_WIDTH / 2;
        int row = 100 + center;
        assertTrue(new Color(background.getRGB(center, row)).getRed() > 240);
        // 同时检查中心和左右边，确保两处都画出了阴影，且只有真实缺口的轮廓与拼块一致。
        for (int column : List.of(center, center - 34, center + 34)) {
            boolean opaque = (piece.getRGB(column, row) >>> 24) == 255;
            assertEquals(layout.target().contains(column, row), opaque);
            assertEquals(opaque, new Color(background.getRGB(targetLeft + column, row)).getRed() < 180);
            assertEquals(layout.decoy().contains(column, row), new Color(background.getRGB(decoyLeft + column, row)).getRed() < 180);
        }

        assertEquals(targetLeft, generated.targetLeft());
        var track = SliderCaptchaGatewayTests.track();
        for (int position : List.of(targetLeft, decoyLeft)) {
            int left = Math.round(position / 2f);
            track.setLeft(left);
            track.getTrackList().getLast().setX((float) left);
            assertEquals(position == targetLeft, SliderCaptchaValidator.matches(track, generated.targetLeft()));
        }
    }

    @Test
    void generatesAlignedImagesUsingTheOriginalBackgroundPixels() throws IOException {
        var generator = new SliderCaptchaGenerator();
        var originals = List.of(original("autumn-forest"), original("coastal-cliffs"), original("mountain-lake"), original("tea-hills"));
        for (int sample = 0; sample < 8; sample++) {
            var generated = generator.generate();
            var challenge = generated.challenge();
            assertNull(challenge.getChallengeId());
            var background = decode(challenge.getBackgroundImage(), "jpeg");
            var piece = decode(challenge.getTemplateImage(), "png");
            assertEquals(600, background.getWidth());
            assertEquals(360, background.getHeight());
            assertEquals(110, piece.getWidth());
            assertEquals(background.getHeight(), piece.getHeight());
            assertEquals(challenge.getBackgroundImageWidth(), background.getWidth());
            assertEquals(challenge.getBackgroundImageHeight(), background.getHeight());
            assertEquals(challenge.getTemplateImageWidth(), piece.getWidth());
            assertEquals(challenge.getTemplateImageHeight(), piece.getHeight());
            assertTrue(piece.getColorModel().hasAlpha());
            assertFalse(background.getColorModel().hasAlpha());
            assertTrue(generated.targetLeft() > piece.getWidth());
            assertTrue(generated.targetLeft() + piece.getWidth() <= background.getWidth());

            // 在透明区域之外，除抗锯齿和描边外，拼块像素应与某张原图的对应位置完全一致。
            int opaquePixels = 0;
            int[] matchingPixels = new int[originals.size()];
            for (int row = 0; row < piece.getHeight(); row++) {
                for (int column = 0; column < piece.getWidth(); column++) {
                    int pixel = piece.getRGB(column, row);
                    if ((pixel >>> 24) == 255) {
                        opaquePixels++;
                        for (int index = 0; index < originals.size(); index++) {
                            if (originals.get(index).getRGB(generated.targetLeft() + column, row) == pixel) {
                                matchingPixels[index]++;
                            }
                        }
                    }
                }
            }
            assertTrue(opaquePixels > 2000 && opaquePixels < 8000);
            assertTrue(java.util.Arrays.stream(matchingPixels).max().orElseThrow() > opaquePixels / 2);
        }
    }

    private static BufferedImage original(String name) throws IOException {
        try (var stream = SliderCaptchaGeneratorTests.class.getResourceAsStream("/captcha/backgrounds/" + name + ".jpg")) {
            return ImageIO.read(stream);
        }
    }

    private static BufferedImage decode(String data, String format) throws IOException {
        String prefix = "data:image/" + format + ";base64,";
        assertTrue(data.startsWith(prefix));
        return ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(data.substring(prefix.length()))));
    }
}
