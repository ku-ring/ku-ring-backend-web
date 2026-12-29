package com.kustacks.kuring.worker.update.notice;

import com.kustacks.kuring.common.exception.InternalLogicException;
import com.kustacks.kuring.common.exception.code.ErrorCode;
import com.kustacks.kuring.common.featureflag.FeatureFlags;
import com.kustacks.kuring.message.application.service.FirebaseNotificationService;
import com.kustacks.kuring.notice.application.port.out.NoticeCommandPort;
import com.kustacks.kuring.notice.application.port.out.NoticeQueryPort;
import com.kustacks.kuring.notice.domain.CategoryName;
import com.kustacks.kuring.notice.domain.Notice;
import com.kustacks.kuring.worker.dto.ComplexNoticeFormatDto;
import com.kustacks.kuring.worker.scrap.KuisHomepageNoticeScraperTemplate;
import com.kustacks.kuring.worker.scrap.client.notice.LibraryNoticeApiClient;
import com.kustacks.kuring.worker.scrap.noticeinfo.KuisHomepageNoticeInfo;
import com.kustacks.kuring.worker.update.notice.dto.response.CommonNoticeFormatDto;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.client.HttpClientErrorException;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.awaitility.Awaitility.await;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("스케줄러 : KuisHomepageNoticeUpdater 도서관 장애 격리")
@ExtendWith(MockitoExtension.class)
@Timeout(10)
class KuisHomepageNoticeUpdaterIsolationTest {

    private static final int WAIT_MILLIS = 3000;

    @Mock
    private FirebaseNotificationService notificationService;

    @Mock
    private LibraryNoticeApiClient libraryNoticeApiClient;

    @Mock
    private KuisHomepageNoticeScraperTemplate scraperTemplate;

    @Mock
    private KuisHomepageNoticeInfo bachelorNoticeInfo;

    @Mock
    private NoticeCommandPort noticeCommandPort;

    @Mock
    private NoticeQueryPort noticeQueryPort;

    private volatile Instant now = Instant.parse("2026-12-27T22:00:00Z"); // 한국 시간 월요일 오전 7시
    private ThreadPoolTaskExecutor executor;
    private KuisHomepageNoticeUpdater updater;

    @BeforeEach
    void setUp() {
        executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.initialize();

        InstantSource currentTime = () -> now;
        updater = new KuisHomepageNoticeUpdater(
                executor, notificationService, libraryNoticeApiClient, scraperTemplate, new NoticeUpdateSupport(),
                List.of(bachelorNoticeInfo), noticeCommandPort, noticeQueryPort, new FeatureFlags.AlwaysEnabledFeatureFlags(),
                currentTime.withZone(ZoneId.of("Asia/Seoul"))
        );

        when(bachelorNoticeInfo.getCategoryName()).thenReturn(CategoryName.BACHELOR);
        when(scraperTemplate.scrap(any(), any())).thenReturn(List.of(
                new ComplexNoticeFormatDto(List.of(), List.of(noticeDto("school-1")))
        ));
        when(noticeCommandPort.saveAllCategoryNoticesAndReturn(any())).then(returnsFirstArg());
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
    }

    @DisplayName("도서관 공지 요청이 실패해도 학교 공지를 저장하고 알림을 보낸다")
    @Test
    void libraryRequestFailure() {
        // given
        when(libraryNoticeApiClient.request(CategoryName.LIBRARY))
                .thenThrow(HttpClientErrorException.create(HttpStatus.FORBIDDEN, "Forbidden", null, null, null));

        // when
        updater.update();

        // then
        verifyNotificationSent("school-1");
    }

    @DisplayName("도서관 공지 저장이 실패해도 학교 공지를 저장하고 알림을 보낸다")
    @Test
    void librarySaveFailure() {
        // given
        when(libraryNoticeApiClient.request(CategoryName.LIBRARY)).thenReturn(List.of(noticeDto("library-1")));
        when(noticeCommandPort.saveAllCategoryNoticesAndReturn(argThat(notices -> contains(notices, "library-1"))))
                .thenThrow(new IllegalStateException("저장 실패"));

        // when
        updater.update();

        // then
        verifyNotificationSent("school-1");
    }

    @DisplayName("도서관 공지 알림 발송이 실패해도 학교 공지를 저장하고 알림을 보낸다")
    @Test
    void libraryNotificationFailure() {
        // given
        when(libraryNoticeApiClient.request(CategoryName.LIBRARY)).thenReturn(List.of(noticeDto("library-1")));
        doThrow(new InternalLogicException(ErrorCode.FB_FAIL_SEND))
                .when(notificationService).sendNotifications(argThat(notices -> contains(notices, "library-1")));

        // when
        updater.update();

        // then
        verifyNotificationSent("library-1");
        verifyNotificationSent("school-1");
    }

    @DisplayName("도서관 응답이 늦어져도 기다리지 않고 학교 공지 알림을 보낸다")
    @Test
    void slowLibraryResponse() {
        // given
        CountDownLatch libraryResponse = new CountDownLatch(1);
        when(libraryNoticeApiClient.request(CategoryName.LIBRARY)).thenAnswer(invocation -> {
            libraryResponse.await();
            return List.of(noticeDto("library-1"));
        });

        // when
        updater.update();

        // then
        verifyNotificationSent("school-1");

        libraryResponse.countDown();
        verifyNotificationSent("library-1");
    }

    @DisplayName("도서관 수집이 잠시 실패했다가 복구되면 그 사이의 공지도 알림을 보낸다")
    @Test
    void recoverFromShortOutage() {
        // given
        when(libraryNoticeApiClient.request(CategoryName.LIBRARY))
                .thenThrow(new IllegalStateException("요청 실패"))
                .thenReturn(List.of(noticeDto("library-1")));

        // when
        updateAfter(Duration.ZERO);
        updateAfter(Duration.ofDays(1));

        // then
        verifyNotificationSent("library-1");
    }

    @DisplayName("도서관 수집이 하루 넘게 실패했다가 복구되면 밀린 공지는 저장만 하고, 다음 수집부터 알림을 보낸다")
    @Test
    void recoverFromLongOutage() {
        // given
        when(libraryNoticeApiClient.request(CategoryName.LIBRARY))
                .thenThrow(new IllegalStateException("요청 실패"))
                .thenThrow(new IllegalStateException("요청 실패"))
                .thenReturn(List.of(noticeDto("library-1")))
                .thenReturn(List.of(noticeDto("library-2")));

        // when
        updateAfter(Duration.ZERO);
        updateAfter(Duration.ofDays(1));
        updateAfter(Duration.ofMinutes(10));
        updateAfter(Duration.ofMinutes(10));

        // then
        verify(noticeCommandPort).saveAllCategoryNoticesAndReturn(argThat(notices -> contains(notices, "library-1")));
        verify(notificationService, never()).sendNotifications(argThat(notices -> contains(notices, "library-1")));
        verifyNotificationSent("library-2");
    }

    private void updateAfter(Duration elapsed) {
        now = now.plus(elapsed);
        long completedTaskCount = executor.getThreadPoolExecutor().getCompletedTaskCount();

        updater.update();

        // 도서관과 학교 공지 작업이 모두 끝날 때까지 기다린다
        await().atMost(Duration.ofMillis(WAIT_MILLIS))
                .until(() -> executor.getThreadPoolExecutor().getCompletedTaskCount() == completedTaskCount + 2);
    }

    private void verifyNotificationSent(String articleId) {
        verify(notificationService, timeout(WAIT_MILLIS)).sendNotifications(argThat(notices -> contains(notices, articleId)));
    }

    private static boolean contains(List<? extends Notice> notices, String articleId) {
        return notices != null && notices.stream().anyMatch(notice -> articleId.equals(notice.getArticleId()));
    }

    private static CommonNoticeFormatDto noticeDto(String articleId) {
        return CommonNoticeFormatDto.builder()
                .articleId(articleId)
                .postedDate("2026-12-28")
                .updatedDate("2026-12-28")
                .subject("공지 " + articleId)
                .fullUrl("https://www.konkuk.ac.kr/" + articleId)
                .important(false)
                .viewCount(1)
                .build();
    }
}
