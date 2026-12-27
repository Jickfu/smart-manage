package sm.domain.sys.base.feature.contract;

/** 已登记功能的目录路径。名称和排序包含平台管理员的自定义值。 */
public record FeaturePath(Long domainId, String domainName, Integer domainSeq,
        Long appId, String appName, Integer appSeq,
        Long featureId, String featureKey, String featureName, Integer featureSeq, boolean visible) {
}
