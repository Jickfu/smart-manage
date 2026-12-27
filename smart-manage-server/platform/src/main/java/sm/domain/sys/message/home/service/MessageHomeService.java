package sm.domain.sys.message.home.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.message.home.mapper.MessageHomeMapper;
import sm.domain.sys.message.home.model.vo.BroadcastSummaryVO;
import sm.domain.sys.message.home.model.vo.EmailDayVO;
import sm.domain.sys.message.home.model.vo.EmailSummaryVO;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.time.BusinessTime;

@Service
@RequiredArgsConstructor
public class MessageHomeService {
    private final MessageHomeMapper mapper;

    @AdministratorOnly
    public EmailSummaryVO email() {
        return email(Clock.systemUTC());
    }

    EmailSummaryVO email(Clock clock) {
        LocalDateTime now = LocalDateTime.now(clock.withZone(BusinessTime.ZONE));
        LocalDate today = now.toLocalDate();
        LocalDate begin = today.minusDays(6);
        var queue = mapper.queue(now);
        var counts = mapper.daily(begin.atStartOfDay(), today.plusDays(1).atStartOfDay()).stream()
                .collect(Collectors.toMap(EmailDayVO::date, value -> value));
        var trends = IntStream.range(0, 7).mapToObj(begin::plusDays)
                .map(date -> counts.getOrDefault(date, new EmailDayVO(date, 0, 0, 0))).toList();
        return new EmailSummaryVO(today, queue.pending(), queue.retryWait(), queue.oldestWaitSeconds(), trends);
    }

    public BroadcastSummaryVO broadcast() {
        LocalDate today = LocalDate.now(BusinessTime.ZONE);
        return mapper.broadcast(today, today.atStartOfDay(), today.plusDays(1).atStartOfDay());
    }
}
