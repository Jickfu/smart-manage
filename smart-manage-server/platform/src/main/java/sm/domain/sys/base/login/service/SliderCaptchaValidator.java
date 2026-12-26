package sm.domain.sys.base.login.service;

import java.util.List;

import sm.domain.sys.base.login.model.form.CaptchaTrackForm;
import sm.domain.sys.base.login.model.form.CaptchaTrackPointForm;

import static sm.domain.sys.base.login.service.SliderCaptchaGenerator.HEIGHT;
import static sm.domain.sys.base.login.service.SliderCaptchaGenerator.PIECE_WIDTH;
import static sm.domain.sys.base.login.service.SliderCaptchaGenerator.WIDTH;

/** 按服务端原图坐标校验拼图，再核对相对拖动事件与最终位置的一致性。 */
final class SliderCaptchaValidator {
    // 在登录页 300 像素宽的画布上允许左右各 4 像素，缩放不能放大原图容差。
    private static final int POSITION_TOLERANCE = 8;

    private SliderCaptchaValidator() {
    }

    static boolean matches(CaptchaTrackForm track, int targetLeft) {
        int width = track.getBackgroundImageWidth();
        int height = track.getBackgroundImageHeight();
        int pieceWidth = track.getTemplateImageWidth();
        int left = track.getLeft();
        // 与画布一致，先乘再除，避免提前计算缩放比例导致半像素向下取整。
        if (height != Math.round(HEIGHT * width / (double) WIDTH)
                || pieceWidth != Math.round(PIECE_WIDTH * width / (double) WIDTH)
                || track.getTemplateImageHeight() != height || track.getTop() != 0 || left > width - pieceWidth) {
            return false;
        }
        if (Math.abs(left * WIDTH - targetLeft * width) > POSITION_TOLERANCE * width) {
            return false;
        }
        return matchesDrag(track.getTrackList(), track.getStopTime() - track.getStartTime(), left, width - pieceWidth);
    }

    private static boolean matchesDrag(List<CaptchaTrackPointForm> points, long duration, int left, int maxLeft) {
        // 浏览器降低时钟精度时，整个拖动可能落在同一刻度内。时间可以相等，但不能倒退。
        var first = points.getFirst();
        var last = points.getLast();
        if (!"down".equals(first.getType()) || !"up".equals(last.getType()) || first.getX() != 0 || first.getY() != 0
                || last.getT() < first.getT() || last.getT() > duration) {
            return false;
        }
        float previousTime = first.getT();
        for (int index = 1; index < points.size() - 1; index++) {
            var point = points.get(index);
            if (!"move".equals(point.getType()) || point.getT() < previousTime || point.getT() > last.getT()) {
                return false;
            }
            previousTime = point.getT();
        }
        // 浮点偏移从浏览器双精度转换为单精度后，在半像素处可能与画布取整相差 1 像素。
        int releaseLeft = Math.clamp(Math.round(last.getX()), 0, maxLeft);
        return Math.abs(left - releaseLeft) <= 1;
    }
}
