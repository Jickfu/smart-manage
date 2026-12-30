package sm.domain.workflow.process.flow.service;

import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.workflow.process.flow.mapper.DesignMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.model.entity.DesignEntity;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.system.workflow.WorkflowInstallation.Baseline;
import sm.system.workflow.WorkflowInstallation.Plan;

/** 来源包只能升级本方案上次实际安装的定义。现场启停、发布授权与定义分开核对，不属于定义基线。 */
@Component
@RequiredArgsConstructor
class DeliveryBaseline {
    private final DesignMapper designs;
    private final ReleaseMapper releases;

    Current current(String code) {
        var design = designs.selectOne(new LambdaQueryWrapper<DesignEntity>().eq(DesignEntity::getCode, code));
        var release = design == null || design.getPublishedVersion() == 0
                ? null
                : releases.selectOne(new LambdaQueryWrapper<ReleaseEntity>().eq(ReleaseEntity::getDefinitionId, design.getId())
                        .eq(ReleaseEntity::getPublishedVersion, design.getPublishedVersion()));
        return new Current(design, release);
    }

    record Current(DesignEntity design, ReleaseEntity release) {
        int version() {
            return design == null ? 0 : design.getPublishedVersion();
        }

        String digest() {
            var evidence = new ReviewEvidence();
            evidence.add("definition", design.getId(), design.getCode(), design.getBusinessType(), design.getName(), design.getVersion(), version());
            evidence.addModel(design.getModel());
            evidence.add("release", release.getId(), release.getDefinitionId(), release.getCode(), release.getBusinessType(), release.getName(), release.getPublishedVersion());
            evidence.addModel(release.getModel());
            return evidence.finish();
        }

        void verify(String business, Baseline baseline, List<String> issues) {
            if (design != null && !design.getBusinessType().equals(business)) {
                issues.add("目标同编码流程已关联其他单据");
            } else if (baseline == null) {
                if (design != null) {
                    issues.add("目标已有同编码流程，不能接管本地定义");
                }
            } else if (release == null || version() != baseline.version() || !digest().equals(baseline.digest())) {
                issues.add("目标已纳管的流程定义、草稿或发布版本发生变化，请先核对现场修改");
            }
        }

        private static ObjectNode comparable(String publication) {
            // 人员和角色按本地 ID 执行。改名只更新核对信息，不能借显示名缓存的变化生成另一份授权。
            var graph = FlowGraph.readModel(publication);
            for (var node : graph.path("nodes")) {
                ((ObjectNode) node).remove("displayNames");
            }
            return graph;
        }

        Plan plan(DeliveryCompiler.Input input, String model, String publication, ReviewEvidence evidence) {
            if (release != null) {
                // 授权收回或重新签发都会改变审核依据，但绝不能借原版重装重置其授权。
                evidence.add("managed", digest(), release.getVersion(), release.getAutomationAuthorized());
            }
            if (release != null && release.getName().equals(input.name()) && comparable(release.getModel()).equals(comparable(publication))) {
                boolean revoked = FlowGraph.restricted(model) && !Boolean.TRUE.equals(release.getAutomationAuthorized());
                if (revoked) {
                    input.issues().add("既有流程版本的自动执行授权已收回，请先在目标环境核实授权");
                }
                input.details().add("沿用目标流程 V" + version() + (revoked ? " · 自动执行授权已收回" : ""));
                return new Plan(input.code(), input.name(), input.business(), design.getModel(), version(), version(), release.getModel());
            }
            input.details().add("在目标环境发布流程 V" + (version() + 1));
            return new Plan(input.code(), input.name(), input.business(), model, version(), version() + 1, publication);
        }
    }
}
