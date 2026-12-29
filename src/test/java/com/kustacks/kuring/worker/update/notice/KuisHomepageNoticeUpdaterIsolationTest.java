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

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("스케줄러 : KuisHomepageNoticeUpdater 도서관 장애 격리")
@ExtendWith(MockitoExtension.class)
@Timeout(10)
class KuisHomepageNoticeUpdaterIsolationTest {

    private static final int WAIT_MILLIS = 3000;
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-28T01:00:00Z"), ZoneId.of("Asia/Seoul"));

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

    private final CountDownLatch libraryResponse = new CountDownLatch(1);
    private ThreadPoolTaskExecutor executor;
    private KuisHomepageNoticeUpdater updater;

    @BeforeEach
    void setUp() {
        executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setWaitForTasksToCompleteOnShutdown(true); // 도서관과 학교 공지 작업이 모두 끝난 뒤 테스트를 종료한다
        executor.setAwaitTerminationMillis(WAIT_MILLIS);
        executor.initialize();

        updater = new KuisHomepageNoticeUpdater(
                executor, notificationService, libraryNoticeApiClient, scraperTemplate, new NoticeUpdateSupport(),
                List.of(bachelorNoticeInfo), noticeCommandPort, noticeQueryPort, new FeatureFlags.AlwaysEnabledFeatureFlags(), CLOCK
        );

        when(bachelorNoticeInfo.getCategoryName()).thenReturn(CategoryName.BACHELOR);
        when(scraperTemplate.scrap(any(), any())).thenReturn(List.of(
                new ComplexNoticeFormatDto(List.of(), List.of(noticeDto("school-1")))
        ));
        when(noticeCommandPort.saveAllCategoryNoticesAndReturn(any())).then(returnsFirstArg());
    }

    @AfterEach
    void tearDown() {
        libraryResponse.countDown(); // 검증이 실패해도 대기 중인 도서관 작업을 끝낸다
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

    @DisplayName("스레드가 부족해도 도서관보다 학교 공지를 먼저 처리한다")
    @Test
    void schoolNoticesBeforeLibrary() {
        // given
        executor.setCorePoolSize(1);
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

    @DisplayName("밀린 도서관 공지는 저장만 하고, 어제와 오늘 게시된 공지만 알림을 보낸다")
    @Test
    void notifyOnlyRecentLibraryNotices() {
        // given
        when(libraryNoticeApiClient.request(CategoryName.LIBRARY)).thenReturn(List.of(
                noticeDto("library-old", "2026-12-26"),
                noticeDto("library-yesterday", "2026-12-27"),
                noticeDto("library-today", "2026-12-28")
        ));

        // when
        updater.update();

        // then
        verify(notificationService, timeout(WAIT_MILLIS)).sendNotifications(argThat(notices ->
                contains(notices, "library-yesterday") && contains(notices, "library-today") && !contains(notices, "library-old")
        ));
        verify(noticeCommandPort).saveAllCategoryNoticesAndReturn(argThat(notices -> contains(notices, "library-old")));
    }

    private void verifyNotificationSent(String articleId) {
        verify(notificationService, timeout(WAIT_MILLIS)).sendNotifications(argThat(notices -> contains(notices, articleId)));
    }

    private static boolean contains(List<? extends Notice> notices, String articleId) {
        return notices != null && notices.stream().anyMatch(notice -> articleId.equals(notice.getArticleId()));
    }

    private static CommonNoticeFormatDto noticeDto(String articleId) {
        return noticeDto(articleId, "2026-12-28");
    }

    private static CommonNoticeFormatDto noticeDto(String articleId, String postedDate) {
        return CommonNoticeFormatDto.builder()
                .articleId(articleId)
                .postedDate(postedDate)
                .updatedDate(postedDate)
                .subject("공지 " + articleId)
                .fullUrl("https://www.konkuk.ac.kr/" + articleId)
                .important(false)
                .viewCount(1)
                .build();
    }
}
