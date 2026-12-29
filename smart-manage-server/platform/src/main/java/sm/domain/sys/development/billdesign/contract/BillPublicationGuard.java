package sm.domain.sys.development.billdesign.contract;

/** 发布预检和执行在持有对象定义锁时校验已有业务关系，禁止新定义破坏仍在使用的字段约束。 */
public interface BillPublicationGuard {
    void validate(BillDescriptor next);
}
