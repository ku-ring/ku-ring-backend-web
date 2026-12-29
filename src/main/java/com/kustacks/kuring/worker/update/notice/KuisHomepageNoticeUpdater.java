package com.kustacks.kuring.worker.update.notice;

import com.kustacks.kuring.common.featureflag.FeatureFlags;
import com.kustacks.kuring.common.featureflag.KuringFeatures;
import com.kustacks.kuring.message.application.service.FirebaseNotificationService;
import com.kustacks.kuring.notice.application.port.out.NoticeCommandPort;
import com.kustacks.kuring.notice.application.port.out.NoticeQueryPort;
import com.kustacks.kuring.notice.domain.CategoryName;
import com.kustacks.kuring.notice.domain.Notice;
import com.kustacks.kuring.worker.dto.ComplexNoticeFormatDto;
import com.kustacks.kuring.worker.dto.ScrapingResultDto;
import com.kustacks.kuring.worker.scrap.KuisHomepageNoticeScraperTemplate;
import com.kustacks.kuring.worker.scrap.client.notice.LibraryNoticeApiClient;
import com.kustacks.kuring.worker.scrap.noticeinfo.KuisHomepageNoticeInfo;
import com.kustacks.kuring.worker.update.notice.dto.response.CommonNoticeFormatDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

@Slf4j
@Service
@RequiredArgsConstructor
public class KuisHomepageNoticeUpdater {

    private final ThreadPoolTaskExecutor noticeUpdaterThreadTaskExecutor;
    private final FirebaseNotificationService notificationService;
    private final LibraryNoticeApiClient libraryNoticeApiClient;
    private final KuisHomepageNoticeScraperTemplate scrapperTemplate;
    private final NoticeUpdateSupport noticeUpdateSupport;
    private final List<KuisHomepageNoticeInfo> kuisNoticeInfoList;
    private final NoticeCommandPort noticeCommandPort;
    private final NoticeQueryPort noticeQueryPort;
    private final FeatureFlags featureFlags;
    private final Clock clock;

    /*
    학사, 장학, 취창업, 국제, 학생, 산학, 일반, 도서관 공지 갱신
    */
    @Scheduled(cron = "0 0/10 7-19 * * *", zone = "Asia/Seoul") // 학교 공지는 오전 7:00 ~ 오후 7:55분 사이에 10분마다 업데이트 된다.
    public void update() {
        if (featureFlags.isEnabled(KuringFeatures.UPDATE_KUIS_HOMEPAGE_NOTICE.getFeature())) {
            log.info("========== KUIS Hompage 공지 업데이트 시작 ==========");

            for (KuisHomepageNoticeInfo kuisNoticeInfo : kuisNoticeInfoList) {
                CompletableFuture
                        .supplyAsync(
                                () -> updateKuisNoticeAsync(kuisNoticeInfo, KuisHomepageNoticeInfo::scrapLatestPageHtml),
                                noticeUpdaterThreadTaskExecutor
                        ).thenApply(
                                scrapResults -> compareLatestAndUpdateDB(scrapResults, kuisNoticeInfo.getCategoryName())
                        ).thenAccept(
                                notificationService::sendNotifications
                        );
            }

            updateLibraryAsync(); // library는 Kuis공지가 아니라 별도로 수행하며, 학교 공지가 밀리지 않도록 마지막에 수행한다
        }
    }

    @Scheduled(cron = "0 0 22 * * *", zone = "Asia/Seoul") // 전체 업데이트는 매일 오후 10시에 한다.
    public void updateAll() {
        if (featureFlags.isEnabled(KuringFeatures.UPDATE_KUIS_HOMEPAGE_NOTICE.getFeature())) {
            log.info("******** KUIS Hompage 전체 공지 업데이트 시작 ********");

            for (KuisHomepageNoticeInfo kuisNoticeInfo : kuisNoticeInfoList) {
                CompletableFuture
                        .supplyAsync(
                                () -> updateKuisNoticeAsync(kuisNoticeInfo, KuisHomepageNoticeInfo::scrapAllPageHtml),
                                noticeUpdaterThreadTaskExecutor
                        ).thenAccept(
                                scrapResults -> compareAllAndUpdateDB(scrapResults, kuisNoticeInfo.getCategoryName())
                        );
            }
        }
    }

    // 도서관 수집이 실패하거나 응답이 늦더라도 학교 공지의 수집과 알림 발송은 계속 진행되어야 한다
    private void updateLibraryAsync() {
        CompletableFuture
                .runAsync(this::updateLibrary, noticeUpdaterThreadTaskExecutor)
                .exceptionally(e -> {
                    log.error("[{}] 공지 업데이트에 실패했습니다", CategoryName.LIBRARY.getName(), e);
                    return null;
                });
    }

    private void updateLibrary() {
        List<CommonNoticeFormatDto> scrapResults = updateLibraryNotice(CategoryName.LIBRARY);
        List<Notice> notices = compareLibraryLatestAndUpdateDB(scrapResults, CategoryName.LIBRARY);
        notificationService.sendNotifications(filterRecentNotices(notices));
    }

    // 도서관 공지는 늦어도 게시 다음 날 수집되므로, 그보다 오래된 공지는 수집이 중단된 동안 밀린 공지로 보고 알림을 보내지 않는다
    private List<Notice> filterRecentNotices(List<Notice> notices) {
        LocalDate yesterday = LocalDate.now(clock).minusDays(1);
        return notices.stream()
                .filter(notice -> !LocalDate.parse(notice.getPostedDate()).isBefore(yesterday))
                .toList();
    }

    private List<CommonNoticeFormatDto> updateLibraryNotice(CategoryName categoryName) {
        return libraryNoticeApiClient.request(categoryName);
    }

    private List<Notice> compareLibraryLatestAndUpdateDB(List<CommonNoticeFormatDto> scrapResults, CategoryName categoryName) {
        // DB에서 모든 일반 공지 id를 가져와서
        List<String> savedArticleIds = noticeQueryPort.findNormalArticleIdsByCategory(categoryName);

        // db와 싱크를 맞춘다
        return synchronizationWithLibraryDb(scrapResults, savedArticleIds, categoryName);
    }

    private List<Notice> synchronizationWithLibraryDb(List<CommonNoticeFormatDto> scrapResults, List<String> savedArticleIds, CategoryName categoryName) {
        List<Notice> newNotices = noticeUpdateSupport.filteringSoonSaveNotices(scrapResults, savedArticleIds, categoryName);

        List<String> scrapNoticeIds = noticeUpdateSupport.extractNoticeIds(scrapResults);

        List<String> deletedNoticesArticleIds = noticeUpdateSupport.filteringSoonDeleteNoticeIds(savedArticleIds, scrapNoticeIds);

        List<Notice> savedNotices = noticeCommandPort.saveAllCategoryNoticesAndReturn(newNotices);

        if (!deletedNoticesArticleIds.isEmpty()) {
            noticeCommandPort.deleteAllByIdsAndCategory(categoryName, deletedNoticesArticleIds);
        }

        updateViewCounts(scrapResults, categoryName);

        return savedNotices;
    }

    // 여기부터는 KUIS 공지
    private List<ComplexNoticeFormatDto> updateKuisNoticeAsync(KuisHomepageNoticeInfo deptInfo, Function<KuisHomepageNoticeInfo, List<ScrapingResultDto>> decisionMaker) {
        return scrapperTemplate.scrap(deptInfo, decisionMaker);
    }

    private List<Notice> compareLatestAndUpdateDB(List<ComplexNoticeFormatDto> scrapResults, CategoryName categoryName) {
        if (scrapResults.isEmpty()) {
            return Collections.emptyList();
        }

        List<Notice> newNoticeList = new ArrayList<>();
        for (ComplexNoticeFormatDto scrapResult : scrapResults) {
            // DB에서 모든 중요 공지를 가져와서
            List<String> savedImportantArticleIds = noticeQueryPort.findImportantArticleIdsByCategoryName(categoryName);

            // db와 싱크를 맞춘다
            List<Notice> newImportantNotices = saveNewNotices(scrapResult.getImportantNoticeList(), savedImportantArticleIds, categoryName, true);
            newNoticeList.addAll(newImportantNotices);

            // DB에서 모든 일반 공지 id를 가져와서
            List<String> savedNormalArticleIds = noticeQueryPort.findNormalArticleIdsByCategoryName(categoryName);

            // db와 싱크를 맞춘다
            List<Notice> newNormalNotices = saveNewNotices(scrapResult.getNormalNoticeList(), savedNormalArticleIds, categoryName, false);
            newNoticeList.addAll(newNormalNotices);

            updateViewCounts(scrapResult.getAllNoticeList(), categoryName);
        }

        return newNoticeList;
    }

    public void compareAllAndUpdateDB(List<ComplexNoticeFormatDto> scrapResults, CategoryName categoryName) {
        if (scrapResults.isEmpty()) {
            return;
        }

        for (ComplexNoticeFormatDto scrapResult : scrapResults) {
            // DB에서 모든 중요 공지를 가져와서
            List<String> savedImportantArticleIds = noticeQueryPort.findImportantArticleIdsByCategoryName(categoryName);

            // db와 싱크를 맞춘다
            synchronizationWithDb(scrapResult.getImportantNoticeList(), savedImportantArticleIds, categoryName, true);


            // DB에서 모든 일반 공지 id를 가져와서
            List<String> savedNormalArticleIds = noticeQueryPort.findNormalArticleIdsByCategoryName(categoryName);

            // db와 싱크를 맞춘다
            synchronizationWithDb(scrapResult.getNormalNoticeList(), savedNormalArticleIds, categoryName, false);

            updateViewCounts(scrapResult.getAllNoticeList(), categoryName);
        }
    }

    private List<Notice> saveNewNotices(
            List<CommonNoticeFormatDto> scrapResults,
            List<String> savedArticleIds,
            CategoryName categoryName,
            boolean important
    ) {
        List<Notice> newNotices = noticeUpdateSupport.
                filteringSoonSaveNotices(scrapResults, savedArticleIds, categoryName, important);

        if(!important) {
            updateNoticesByImportantToNormal(savedArticleIds, newNotices, categoryName);
        }

        return noticeCommandPort.saveAllCategoryNoticesAndReturn(newNotices);
    }

    private void updateNoticesByImportantToNormal(
            List<String> savedImportantArticleIds,
            List<Notice> newNormalNotices,
            CategoryName categoryName
    ) {
        List<String> changedImportantArticleIds = new ArrayList<>();
        for (Notice notice : newNormalNotices) {
            if (Collections.binarySearch(savedImportantArticleIds, notice.getArticleId()) >= 0) { // 정렬되어있다, 이진탐색으로 O(logN)안에 수행
                changedImportantArticleIds.add(notice.getArticleId());
                newNormalNotices.remove(notice);
            }
        }

        noticeCommandPort.changeNoticeImportantToFalseByArticleId(categoryName, changedImportantArticleIds);
    }

    private void synchronizationWithDb(List<CommonNoticeFormatDto> scrapResults, List<String> savedArticleIds, CategoryName categoryName, boolean important) {
        List<Notice> newNotices = noticeUpdateSupport.filteringSoonSaveNotices(scrapResults, savedArticleIds, categoryName, important);

        List<String> latestNoticeIds = noticeUpdateSupport.extractNoticeIds(scrapResults);

        List<String> deletedNoticesArticleIds = noticeUpdateSupport.filteringSoonDeleteNoticeIds(savedArticleIds, latestNoticeIds);

        Collections.reverse(newNotices);
        noticeCommandPort.saveAllCategoryNotices(newNotices);

        if (!deletedNoticesArticleIds.isEmpty()) {
            noticeCommandPort.deleteAllByIdsAndCategory(categoryName, deletedNoticesArticleIds);
        }
    }

    // 조회수 갱신에 실패하더라도 신규 공지 저장과 알림 발송은 계속 진행되어야 한다
    private void updateViewCounts(List<CommonNoticeFormatDto> scrapResults, CategoryName categoryName) {
        try {
            noticeCommandPort.updateNoticeViewCounts(categoryName, noticeUpdateSupport.extractViewCounts(scrapResults));
        } catch (RuntimeException e) {
            log.warn("[{}] 공지 조회수 갱신에 실패했습니다", categoryName.getName(), e);
        }
    }
}
