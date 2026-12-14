package sm.domain.test;

import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.multipart.MultipartFile;

import sm.domain.sys.scheduler.singleton.contract.SingletonTaskContext;

/** 脚本服务网关测试用的公开领域 Service。 */
public class DemoService {
    public Map<String, String> echo(EchoForm form) {
        return Map.of("message", form.name());
    }

    public String batch(List<EchoForm> forms, List<Long> ids) {
        return forms.getFirst().name() + "-" + ids.getFirst();
    }

    /** 与可调用方法同名，传 null 也不得命中此重载。 */
    public String echo(EchoForm form, HttpServletRequest request) {
        return "错误地调用了请求重载";
    }

    public void respond(HttpServletResponse response) {
    }

    public void upload(List<MultipartFile> files) {
    }

    public void run(SingletonTaskContext context) {
    }

    public record EchoForm(String name) {
    }
}
