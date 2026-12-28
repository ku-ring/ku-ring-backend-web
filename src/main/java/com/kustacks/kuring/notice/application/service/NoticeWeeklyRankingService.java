package com.kustacks.kuring.notice.application.service;

import com.kustacks.kuring.common.annotation.UseCase;
import com.kustacks.kuring.notice.application.port.in.NoticeWeeklyRankingUseCase;
import com.kustacks.kuring.notice.application.port.out.NoticeQueryPort;
import com.kustacks.kuring.notice.application.port.out.NoticeRankingCommandPort;
import com.kustacks.kuring.notice.application.port.out.NoticeRankingQueryPort;
import com.kustacks.kuring.notice.application.port.out.dto.NoticeViewCountDto;
import com.kustacks.kuring.notice.domain.CategoryName;
import com.kustacks.kuring.notice.domain.NoticeViewSnapshot;
import com.kustacks.kuring.notice.domain.NoticeWeeklyRanking;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Slf4j
@UseCase
@Transactional
@RequiredArgsConstructor
public class NoticeWeeklyRankingService implements NoticeWeeklyRankingUseCase {

    private static final int WEEKLY_TOP_NOTICE_SIZE = 5;

    private final NoticeQueryPort noticeQueryPort;
    private final NoticeRankingQueryPort noticeRankingQueryPort;
    private final NoticeRankingCommandPort noticeRankingCommandPort;
    private final Clock clock;

    @Override
    public void rankWeeklyTopNotices() {
        LocalDate weekStartDate = LocalDate.now(clock).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

        // 이미 집계한 주에 다시 실행되면 기준값이 이번 주 값으로 바뀌어 있어 증가분이 모두 0이 된다.
        // 그대로 저장하면 이번 주 순위가 빈 목록으로 덮어써지므로, 순위와 기준값을 건드리지 않고 건너뛴다
        if (noticeRankingQueryPort.existsWeeklyRankings(weekStartDate)) {
            log.info("{} 주의 인기 공지가 이미 집계되어 있어 다시 집계하지 않습니다", weekStartDate);
            return;
        }

        List<NoticeViewCountDto> currentViewCounts = noticeQueryPort.findAllViewCountsExceptDepartment();
        List<NoticeViewSnapshot> snapshots = noticeRankingQueryPort.findAllViewSnapshots();
        Map<NoticeKey, Integer> previousViewCounts = snapshots.stream()
                .collect(Collectors.toMap(
                        snapshot -> new NoticeKey(snapshot.getCategoryName(), snapshot.getArticleId()),
                        NoticeViewSnapshot::getViewCount,
                        Math::max
                ));
        LocalDate newNoticeSince = resolveNewNoticeSince(snapshots, weekStartDate);

        List<NoticeWeeklyRanking> rankings = rank(weekStartDate, newNoticeSince, currentViewCounts, previousViewCounts);
        noticeRankingCommandPort.saveWeeklyRankings(weekStartDate, rankings);

        replaceViewSnapshots(currentViewCounts);
    }

    @Override
    public void initializeViewSnapshotsIfAbsent() {
        if (noticeRankingQueryPort.existsViewSnapshots()) {
            return;
        }

        replaceViewSnapshots(noticeQueryPort.findAllViewCountsExceptDepartment());
    }

    private void replaceViewSnapshots(List<NoticeViewCountDto> currentViewCounts) {
        LocalDateTime recordedAt = LocalDateTime.now(clock);

        // 조회수가 아직 수집되지 않은(0) 공지는 기준값으로 남기지 않는다.
        noticeRankingCommandPort.replaceViewSnapshots(
                currentViewCounts.stream()
                        .filter(notice -> notice.getViewCount() > 0)
                        .map(notice -> new NoticeViewSnapshot(notice.getCategoryName(), notice.getArticleId(), notice.getViewCount(), recordedAt))
                        .toList()
        );
    }

    /*
    기준값이 없는 공지를 새 공지로 볼 게시일의 시작을 정한다.
    기준값은 일요일 오후 10시 수집 뒤에 기록되므로, 그 이후(도서관은 마지막 수집인 오후 7시 50분 이후) 게시되어
    월요일에 처음 수집된 공지는 지난주 날짜로 게시됐어도 기준값이 없다. 이런 공지가 빠지지 않도록
    이번 주 시작일과 기준값 기록일 중 이른 날짜부터 게시된 공지를 새 공지로 본다.
    */
    private LocalDate resolveNewNoticeSince(List<NoticeViewSnapshot> snapshots, LocalDate weekStartDate) {
        return snapshots.stream()
                .map(snapshot -> snapshot.getRecordedAt().toLocalDate())
                .max(Comparator.naturalOrder())
                .filter(recordedDate -> recordedDate.isBefore(weekStartDate))
                .orElse(weekStartDate);
    }

    private List<NoticeWeeklyRanking> rank(
            LocalDate weekStartDate,
            LocalDate newNoticeSince,
            List<NoticeViewCountDto> currentViewCounts,
            Map<NoticeKey, Integer> previousViewCounts
    ) {
        List<WeeklyViewCount> topNotices = currentViewCounts.stream()
                .map(notice -> new WeeklyViewCount(notice, calculateWeeklyViewCount(notice, previousViewCounts, newNoticeSince)))
                .filter(weeklyViewCount -> weeklyViewCount.viewCount() > 0)
                .sorted(Comparator.comparingInt(WeeklyViewCount::viewCount).reversed()
                        .thenComparing(weeklyViewCount -> weeklyViewCount.notice().getPostedDate(), Comparator.reverseOrder()))
                .limit(WEEKLY_TOP_NOTICE_SIZE)
                .toList();

        return IntStream.range(0, topNotices.size())
                .mapToObj(index -> toRanking(weekStartDate, index + 1, topNotices.get(index)))
                .toList();
    }

    private int calculateWeeklyViewCount(
            NoticeViewCountDto notice,
            Map<NoticeKey, Integer> previousViewCounts,
            LocalDate newNoticeSince
    ) {
        Integer previousViewCount = previousViewCounts.get(new NoticeKey(notice.getCategoryName(), notice.getArticleId()));
        if (previousViewCount != null) {
            return Math.max(notice.getViewCount() - previousViewCount, 0);
        }

        // 지난 스냅샷에 없는 공지는 새 공지로 볼 날짜 이후에 게시된 경우에만 누적 조회수 전체를 이번 주 조회수로 본다.
        // 그보다 전에 게시됐는데 기준값이 없으면 이번 주 증가분을 알 수 없어 제외한다
        if (!notice.getPostedDate().toLocalDate().isBefore(newNoticeSince)) {
            return notice.getViewCount();
        }

        return 0;
    }

    private NoticeWeeklyRanking toRanking(LocalDate weekStartDate, int ranking, WeeklyViewCount weeklyViewCount) {
        NoticeViewCountDto notice = weeklyViewCount.notice();
        return NoticeWeeklyRanking.builder()
                .weekStartDate(weekStartDate)
                .ranking(ranking)
                .noticeId(notice.getId())
                .articleId(notice.getArticleId())
                .subject(notice.getSubject())
                .categoryName(notice.getCategoryName())
                .postedDate(notice.getPostedDate())
                .url(notice.getUrl())
                .viewCount(weeklyViewCount.viewCount())
                .build();
    }

    private record NoticeKey(CategoryName categoryName, String articleId) {
    }

    private record WeeklyViewCount(NoticeViewCountDto notice, int viewCount) {
    }
}
