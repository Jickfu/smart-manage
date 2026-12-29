package sm.domain.sys.development.billconversion.service;

import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;

/** 快照保留设计时可见的结构，依赖卸载后仍能查看，不能代替执行时重新授权。 */
record ConversionSnapshot(ConversionRuleForm rule, BillDescriptor source, BillDescriptor target) {
}
