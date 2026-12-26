package sm.domain.sys.base.motto.service;

import java.util.Objects;
import java.util.regex.Pattern;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.motto.mapper.MottoMapper;
import sm.domain.sys.base.motto.model.MottoPeriod;
import sm.domain.sys.base.motto.model.entity.MottoEntity;
import sm.domain.sys.base.motto.model.form.MottoDeleteForm;
import sm.domain.sys.base.motto.model.form.MottoSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class MottoTxService {
    // 只含空白、零宽格式符或组合标记时头像会显示空行。保留正常文字和表情中的连接符。
    private static final Pattern VISIBLE_CHARACTER = Pattern.compile("[^\\p{Z}\\p{Cf}\\p{M}]");
    private final MottoMapper mapper;

    public Long save(MottoSaveForm form) {
        String period = form.getPeriod();
        if (!MottoPeriod.isValid(period)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请选择有效的展示时段");
        }
        String content = validateContent(form.getContent());
        MottoEntity entity = form.getId() == null ? new MottoEntity() : mapper.selectById(form.getId());
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "箴言不存在");
        }
        if (form.getId() != null && (form.getVersion() == null || !Objects.equals(entity.getVersion(), form.getVersion()))) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "箴言已变化，请刷新后重试");
        }
        entity.setPeriod(period);
        entity.setContent(content);
        try {
            int affected = form.getId() == null ? mapper.insert(entity) : mapper.updateById(entity);
            if (affected != 1) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "箴言已变化，请刷新后重试");
            }
        } catch (DuplicateKeyException exception) {
            // 同一时段的相同正文由数据库唯一约束拦截，允许不同时段复用一句箴言。
            throw new BizException(ResultEnum.UNIQUE_CONFLICT, "该时段已有相同的箴言");
        }
        return entity.getId();
    }

    public void delete(MottoDeleteForm form) {
        if (mapper.delete(new LambdaQueryWrapper<MottoEntity>()
                .eq(MottoEntity::getId, form.getId())
                .eq(MottoEntity::getVersion, form.getVersion())) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "箴言已变化或删除，请刷新后重试");
        }
    }

    private static String validateContent(String value) {
        if (value == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请输入箴言正文");
        }
        int start = 0;
        int end = value.length();
        while (start < end && isEdgeSpace(value.charAt(start))) {
            start++;
        }
        while (end > start && isEdgeSpace(value.charAt(end - 1))) {
            end--;
        }
        String content = value.substring(start, end);
        // 存储单行纯文本，换行由头像弹层根据可用宽度决定。按码点计数以兼容扩展汉字。
        if (content.codePointCount(0, content.length()) > 100 || !VISIBLE_CHARACTER.matcher(content).find()
                || content.codePoints().anyMatch(codePoint -> Character.isISOControl(codePoint)
                        || codePoint == 0x2028 || codePoint == 0x2029
                        || codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "箴言正文须为1～100个字符，不能全为空白或包含换行、控制字符");
        }
        return content;
    }

    // 与浏览器 trim() 一致，避免复制文本时带入的不换行空格和 BOM 绕过同一时段的去重。
    private static boolean isEdgeSpace(char character) {
        return Character.isSpaceChar(character) || character == 0xFEFF || character >= 0x09 && character <= 0x0D;
    }
}
