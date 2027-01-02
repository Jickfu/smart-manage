package sm.domain.sys.development.appsolution.model.form;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "保存应用方案")
public record SolutionSaveForm(
        @Schema(description = "ID") Long id,
        @Schema(description = "草稿并发版本") Integer version,
        @Schema(description = "不可变方案编码") String number,
        @Schema(description = "方案名称") String name,
        @Schema(description = "领域与应用编码，以点分隔") String application,
        @Schema(description = "单据及业务基础资料的对象键") List<String> bills,
        @Schema(description = "转换规则编码") List<String> rules,
        @Schema(description = "流程编码及选定的发布版本，每个流程至多选一版") List<SolutionFlowForm> flows,
        @Schema(description = "首次保存时所属的应用开发分组") Long workspaceGroupId,
        @Schema(description = "报表键，须同时选入其源单据") List<String> reports,
        @Schema(description = "打印模板键，须同时选入相应单据或报表") List<String> prints) {

    public SolutionSaveForm(Long id, Integer version, String number, String name, String application, List<String> bills, List<String> rules, List<SolutionFlowForm> flows, Long workspaceGroupId, List<String> reports) {
        this(id, version, number, name, application, bills, rules, flows, workspaceGroupId, reports, List.of());
    }

    public SolutionSaveForm(Long id, Integer version, String number, String name, String application, List<String> bills, List<String> rules, List<SolutionFlowForm> flows, Long workspaceGroupId) {
        this(id, version, number, name, application, bills, rules, flows, workspaceGroupId, List.of());
    }

    public SolutionSaveForm(Long id, Integer version, String number, String name, String application, List<String> bills, List<String> rules, List<SolutionFlowForm> flows) {
        this(id, version, number, name, application, bills, rules, flows, null);
    }
}
