package sm.domain.demo.repair;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.demo.DemoSolutionFixture;
import sm.domain.sys.base.app.service.AppDevelopmentService;
import sm.domain.sys.development.billconversion.model.form.ConversionFileForm;
import sm.domain.sys.development.billconversion.service.BillConversionService;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness.FieldOption;
import sm.system.workflow.WorkflowBusiness.InputKind;
import sm.system.workflow.WorkflowBusinessCatalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class RepairSolutionPostgresTests extends DemoSolutionFixture {
    private static final String APPLICATION = "demo.repair";
    private static final String REQUEST = APPLICATION + ".request";

    @Test
    void publishesTheRepairServiceForDesignButCannotLaunchWithoutApproval() throws IOException {
        // 直接使用样板声明的审批开关，避免测试覆盖掉报修单的必审设置。
        var samples = Path.of("docs", "repair");
        var objects = List.of("equipment", "request", "work_order");
        var definitions = new ArrayList<BillDefinitionForm>();
        for (String key : objects) {
            var sample = json.readTree(Files.readString(samples.resolve(key + ".bill.json")));
            var definition = json.treeToValue(sample.required("definition"), BillDefinitionForm.class);
            assertThat(definition.objectKey()).isEqualTo(APPLICATION + "." + key);
            definitions.add(definition);
        }
        var conversion = Files.readString(samples.resolve("request-work-order.conversion.json"));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long application = createApplication("repair", "设备维修");
            var designs = context.getBean(BillDesignService.class);
            for (var definition : definitions) {
                var saved = designs.save(new BillDesignForm(null, null, definition));
                var published = designs.publish(new BillDesignForm(saved.objectKey(), saved.version(), null));
                assertThat(published.publishedVersion()).isOne();
            }
            var file = json.readValue(conversion, ConversionFileForm.class);
            var preview = context.getBean(BillConversionService.class).validateFile(file);
            assertThat(preview.rule()).isEqualTo(file.rule());
            assertThat(preview.source().objectKey()).isEqualTo(REQUEST);
            assertThat(preview.target().objectKey()).isEqualTo(APPLICATION + ".work_order");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_conversion WHERE number=?", Integer.class, file.number())).isZero();
            publishConversion(conversion, null);
            var catalog = context.getBean(WorkflowBusinessCatalog.class);
            var business = catalog.findForDesign(REQUEST).orElseThrow();
            var hints = business.fieldHints();
            assertThat(hints.get("priority").options()).containsExactly(new FieldOption("NORMAL", "普通", false), new FieldOption("URGENT", "紧急", false));
            assertThat(hints.get("equipment").kind()).isEqualTo(InputKind.REFERENCE);
            assertThat(hints.get("equipment").options()).isEmpty();
            assertThat(hints.get("billId").kind()).isEqualTo(InputKind.REFERENCE);
            assertThat(business.services()).singleElement().satisfies(service -> {
                assertThat(service.key(REQUEST)).isEqualTo("demo.repair.request:createRepairOrder");
                assertThat(service.privateToDocument()).isTrue();
                assertThat(service.writes()).isTrue();
                assertThat(service.inputs()).singleElement().satisfies(input -> assertThat(input.key()).isEqualTo("requestId"));
                assertThat(service.output().key()).isEqualTo("work_orderId");
                assertThat(service.revision()).isEqualTo("1");
            });
            enableMenus(APPLICATION, definitions.size());
            assertThatThrownBy(() -> context.getBean(AppDevelopmentService.class).activate(application))
                    .isInstanceOf(BizException.class).hasMessageContaining("工作流");
            assertThat(catalog.find(REQUEST)).isEmpty();
        });
    }
}
