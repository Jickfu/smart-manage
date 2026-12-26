package sm.domain.sys.base.user.contract;

/** 按用户分别对主职、启用账号主职和兼职去重，三种人数可能重叠。 */
public record AssignmentCounts(int primaryUserCount, int enabledPrimaryUserCount, int secondaryUserCount) {
}
