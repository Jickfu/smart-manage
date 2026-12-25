package sm.domain.demo.office.common;

import java.util.List;
import java.util.Objects;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.system.workflow.WorkflowSubmission;

/** 仅为已完成数据范围过滤的单据填充显示值，不向流程或列表暴露用户目录中的其他字段。 */
@Component
@RequiredArgsConstructor
public class OfficeReferenceReader {
    private final OrgReferenceReader organizations;
    private final UserReferenceReader users;
    private final ObjectProvider<WorkflowSubmission> workflows;

    public interface Document {
        Long getOrgId();

        Long getApplicantId();

        void setOrgName(String name);

        void setApplicantName(String name);
    }

    public interface Application extends Document {
        Long getCurrentInstanceId();

        void setProgress(WorkflowSubmission.Progress progress);
    }

    public void names(List<? extends Document> rows) {
        if (rows.isEmpty()) {
            return;
        }
        var departments = organizations.findByIds(rows.stream().map(Document::getOrgId).distinct().toList());
        var applicants = users.findByIds(rows.stream().map(Document::getApplicantId).distinct().toList());
        for (var row : rows) {
            var org = departments.get(row.getOrgId());
            var applicant = applicants.get(row.getApplicantId());
            row.setOrgName(org == null ? "组织已失效" : org.name());
            row.setApplicantName(applicant == null ? "用户已失效" : applicant.name());
        }
    }

    public void applications(String type, List<? extends Application> rows) {
        names(rows);
        var ids = rows.stream().map(Application::getCurrentInstanceId).filter(Objects::nonNull).distinct().toList();
        var workflow = workflows.getIfAvailable();
        if (ids.isEmpty() || workflow == null) {
            return;
        }
        var byInstance = workflow.currentRounds(type, ids);
        for (var row : rows) {
            if (row.getCurrentInstanceId() != null) {
                row.setProgress(byInstance.get(row.getCurrentInstanceId()));
            }
        }
    }
}
