package sm.domain.workflow.process.flow.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import org.springframework.stereotype.Component;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 只负责执行已发布脚本的运算部分。子进程卡死、超预算或异常退出一律不交付动作。 */
@Component
class ScriptRunner {
    // 试算只占用独立槽位，避免管理端试跑使正式审批因资源忙被挂起。
    private final Semaphore previewSlot = new Semaphore(1);

    Object preview(String script, String variables) {
        FlowRules.check(previewSlot.tryAcquire(), "已有脚本正在试算，请稍后重试");
        try {
            return evaluate(script, variables);
        } finally {
            previewSlot.release();
        }
    }

    Object evaluate(String script, String variables) {
        byte[] input = FlowRules.write(Map.of("script", script, "variables", FlowRules.read(variables))).getBytes(StandardCharsets.UTF_8);
        FlowRules.check(input.length <= 65536, "脚本输入超过限制");
        String launcher = Path.of(System.getProperty("java.home"), "bin", System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
        String main = WorkflowScriptProcess.class.getName();
        List<String> command = new ArrayList<>(List.of(launcher, "-Xmx96m", "-XX:MaxMetaspaceSize=96m", "-XX:MaxDirectMemorySize=16m", "-XX:ActiveProcessorCount=1", "-XX:+ExitOnOutOfMemoryError", "-Dloader.main=" + main, "-cp", System.getProperty("java.class.path")));
        // 解压目录也可能包含 BOOT-INF。只有可执行包中的嵌套 JAR 才需要由 Boot 启动器解析依赖。
        boolean nested = WorkflowScriptProcess.class.getResource("WorkflowScriptProcess.class").toExternalForm().startsWith("jar:nested:");
        command.add(nested ? "org.springframework.boot.loader.launch.PropertiesLauncher" : main);
        var builder = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.environment().clear();
        Process process = null;
        try {
            process = builder.start();
            var child = process;
            var output = CompletableFuture.supplyAsync(() -> {
                try (var stream = child.getInputStream()) {
                    return stream.readNBytes(WorkflowScriptProcess.MAX_RESULT_BYTES + 1);
                } catch (IOException exception) {
                    throw new IllegalStateException(exception);
                }
            });
            var transfer = CompletableFuture.runAsync(() -> {
                try (var stream = child.getOutputStream()) {
                    stream.write(input);
                } catch (IOException exception) {
                    throw new IllegalStateException(exception);
                }
            });
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                throw FlowRules.invalid("脚本执行超时");
            }
            transfer.get(1, TimeUnit.SECONDS);
            byte[] bytes = output.get(1, TimeUnit.SECONDS);
            FlowRules.check(process.exitValue() == 0 && bytes.length > 0 && bytes.length <= WorkflowScriptProcess.MAX_RESULT_BYTES, "脚本执行失败或返回值无效");
            var result = FlowRules.read(new String(bytes, StandardCharsets.UTF_8));
            if (result.isNumber()) {
                return FlowRules.number(result.decimalValue());
            }
            return result.isBoolean() ? result.booleanValue() : result.asText();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw FlowRules.invalid("脚本执行中断");
        } catch (BizException rejected) {
            throw rejected;
        } catch (Exception failure) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "受限脚本进程不可用");
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}
