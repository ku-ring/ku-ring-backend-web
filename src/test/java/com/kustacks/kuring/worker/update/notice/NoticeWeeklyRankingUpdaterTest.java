package com.kustacks.kuring.worker.update.notice;

import com.kustacks.kuring.common.featureflag.FeatureFlags;
import com.kustacks.kuring.notice.application.port.in.NoticeWeeklyRankingReportUseCase;
import com.kustacks.kuring.notice.application.port.in.NoticeWeeklyRankingUseCase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@DisplayName("스케줄러 : NoticeWeeklyRankingUpdater")
@ExtendWith(MockitoExtension.class)
class NoticeWeeklyRankingUpdaterTest {

    @Mock
    private NoticeWeeklyRankingUseCase noticeWeeklyRankingUseCase;

    @Mock
    private NoticeWeeklyRankingReportUseCase noticeWeeklyRankingReportUseCase;

    @DisplayName("주간 순위 집계가 끝나면 이어서 리포트 메일을 보낸다")
    @Test
    void sendReportAfterRanking() {
        // given
        NoticeWeeklyRankingUpdater updater = createUpdater(new FeatureFlags.AlwaysEnabledFeatureFlags());

        // when
        updater.update();

        // then
        InOrder inOrder = inOrder(noticeWeeklyRankingUseCase, noticeWeeklyRankingReportUseCase);
        inOrder.verify(noticeWeeklyRankingUseCase).rankWeeklyTopNotices();
        inOrder.verify(noticeWeeklyRankingReportUseCase).sendWeeklyRankingReport();
    }

    @DisplayName("주간 순위 집계에 실패하면 리포트 메일을 보내지 않는다")
    @Test
    void doNotSendReportWhenRankingFails() {
        // given
        doThrow(new IllegalStateException("집계 실패")).when(noticeWeeklyRankingUseCase).rankWeeklyTopNotices();
        NoticeWeeklyRankingUpdater updater = createUpdater(new FeatureFlags.AlwaysEnabledFeatureFlags());

        // when
        updater.update();

        // then
        verifyNoInteractions(noticeWeeklyRankingReportUseCase);
    }

    @DisplayName("리포트 메일 발송에 실패해도 예외를 밖으로 던지지 않는다")
    @Test
    void doNotPropagateReportFailure() {
        // given
        doThrow(new IllegalStateException("발송 실패")).when(noticeWeeklyRankingReportUseCase).sendWeeklyRankingReport();
        NoticeWeeklyRankingUpdater updater = createUpdater(new FeatureFlags.AlwaysEnabledFeatureFlags());

        // when & then
        assertThatCode(updater::update).doesNotThrowAnyException();
        verify(noticeWeeklyRankingUseCase).rankWeeklyTopNotices();
    }

    @DisplayName("홈페이지 공지 업데이트가 꺼져 있으면 집계도 발송도 하지 않는다")
    @Test
    void doNothingWhenFeatureDisabled() {
        // given
        NoticeWeeklyRankingUpdater updater = createUpdater(new FeatureFlags.AlwaysDisabledFeatureFlags());

        // when
        updater.update();

        // then
        verifyNoInteractions(noticeWeeklyRankingUseCase, noticeWeeklyRankingReportUseCase);
    }

    private NoticeWeeklyRankingUpdater createUpdater(FeatureFlags featureFlags) {
        return new NoticeWeeklyRankingUpdater(noticeWeeklyRankingUseCase, noticeWeeklyRankingReportUseCase, featureFlags);
    }
}
