package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.function.Function;

/** 同库业务参与者按本次实际写入的对象登记诊断，禁止传入业务参数值、单据正文或异常消息。 */
public interface BillOperationLog {
    record Host(String objectKey, int version, long orgId, long userId, String command, String handler, boolean notification) {
    }

    record Sample(String event, String handler, String binding, long nanos, boolean success) {
    }

    @FunctionalInterface
    interface Recorder {
        void phase(Sample sample);
    }

    <T> T capture(Host host, List<Sample> prepared, Function<Recorder, T> operation);
}
