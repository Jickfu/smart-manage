package sm.domain.sys.development.common;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;

/** 节点内的短期诊断，仅记录正式插件回调结果。回调成功并不保证后续业务事务提交。 */
public final class PluginActivity {
    public record Host(String key, int version) {
    }

    private record Binding(Host host, String id) {
    }

    public record Sample(LocalDateTime time, long micros, boolean success) {
    }

    private final LinkedHashMap<Binding, Sample> samples = new LinkedHashMap<>();

    public synchronized void record(Host host, String id, long elapsedNanos, boolean success) {
        var binding = new Binding(host, id);
        samples.putLast(binding, new Sample(LocalDateTime.now(), elapsedNanos / 1000, success));
        if (samples.size() > 1024) {
            samples.pollFirstEntry();
        }
    }

    public synchronized Sample recent(Host host, String id) {
        var sample = samples.get(new Binding(host, id));
        return sample != null && sample.time().isAfter(LocalDateTime.now().minusHours(1)) ? sample : null;
    }
}
