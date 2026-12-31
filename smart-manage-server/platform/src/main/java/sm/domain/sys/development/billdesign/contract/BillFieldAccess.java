package sm.domain.sys.development.billdesign.contract;

import java.util.Set;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 使用发布字段标识表达当前身份的额外限制，不能用它替代对象、操作、行或系统只读校验。 */
public record BillFieldAccess(Set<String> hidden, Set<String> readOnly) {
    public static final BillFieldAccess UNRESTRICTED = new BillFieldAccess(Set.of(), Set.of());

    public BillFieldAccess {
        hidden = Set.copyOf(hidden);
        readOnly = Set.copyOf(readOnly);
    }

    public boolean readable(String fieldId) {
        return fieldId != null && !hidden.contains(fieldId);
    }

    public boolean writable(String fieldId) {
        return readable(fieldId) && !readOnly.contains(fieldId);
    }

    public void requireRead(String fieldId) {
        if (!readable(fieldId)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "缺少所需字段的读取权限");
        }
    }

    public void requireWrite(String fieldId) {
        if (!writable(fieldId)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "缺少所需字段的写入权限");
        }
    }
}
