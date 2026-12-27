package sm.domain.workflow.process.flow.service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScriptRunnerTests {
    @Test
    void scriptExchangesLargeInputAndOutputWithOneFreeCommonPoolWorker() throws Exception {
        // 单独启动测试 JVM，避免改变其他测试使用的公共池或受构建机 CPU 数量影响。
        String executable = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", executable).toString(),
                "-Djava.util.concurrent.ForkJoinPool.common.parallelism=2", "-cp", System.getProperty("java.class.path"),
                ScriptRunnerTests.class.getName()).redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), "脚本通信验证超时");
            assertEquals(0, process.exitValue(), new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        } finally {
            process.destroyForcibly();
        }
    }

    public static void main(String[] args) throws Exception {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        ForkJoinPool.commonPool().submit(() -> {
            started.countDown();
            release.await();
            return null;
        });
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            String input = "abcdef".repeat(10000);
            assertEquals(input.substring(0, 8000), new ScriptRunner().evaluate(
                    "return variables.value.slice(0, 8000);", FlowRules.write(Map.of("value", input))));
        } finally {
            release.countDown();
        }
    }
}
