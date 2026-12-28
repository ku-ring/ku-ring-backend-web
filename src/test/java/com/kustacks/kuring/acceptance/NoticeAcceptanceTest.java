package com.kustacks.kuring.acceptance;

import com.kustacks.kuring.notice.application.port.in.NoticeWeeklyRankingUseCase;
import com.kustacks.kuring.notice.application.port.out.NoticeCommandPort;
import com.kustacks.kuring.notice.application.port.out.NoticeRankingCommandPort;
import com.kustacks.kuring.notice.domain.CategoryName;
import com.kustacks.kuring.notice.domain.DepartmentName;
import com.kustacks.kuring.notice.domain.Notice;
import com.kustacks.kuring.notice.domain.NoticeViewSnapshot;
import com.kustacks.kuring.notice.domain.NoticeWeeklyRanking;
import com.kustacks.kuring.support.IntegrationTestSupport;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static com.kustacks.kuring.acceptance.CategoryStep.지원하는_카테고리_조회_요청;
import static com.kustacks.kuring.acceptance.NoticeStep.*;
import static com.kustacks.kuring.acceptance.UserStep.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

@DisplayName("인수 : 공지사항")
class NoticeAcceptanceTest extends IntegrationTestSupport {

    public static final String NEW_EMAIL = "new-client@konkuk.ac.kr";

    @Autowired
    private NoticeCommandPort noticeCommandPort;

    @Autowired
    private NoticeRankingCommandPort noticeRankingCommandPort;

    @Autowired
    private NoticeWeeklyRankingUseCase noticeWeeklyRankingUseCase;

    @Autowired
    private Clock clock;

    /**
     * Given : 쿠링앱이 실행중이다
     * When : 학생 공지페이지 요청시
     * Then : 학생 공지 목록이 성공적으로 조회된다
     */
    @DisplayName("[v2] 학생 공지사항을 성공적으로 조회한다")
    @Test
    void look_up_university_notice() {
        // when
        var 공지사항_조회_요청_응답 = 공지사항_조회_요청("stu");

        // then
        공지사항_조회_요청_응답_확인(공지사항_조회_요청_응답, "student");
    }

    @DisplayName("[v2] 서버가 지원하는 학교 공지 카테고리 목록을 조회한다")
    @Test
    void look_up_support_university_category() {
        // when
        var 카테고리_조회_요청_응답 = 지원하는_카테고리_조회_요청();

        // then
        assertAll(
                () -> assertThat(카테고리_조회_요청_응답.statusCode()).isEqualTo(HttpStatus.OK.value()),
                () -> assertThat(카테고리_조회_요청_응답.jsonPath().getInt("code")).isEqualTo(200),
                () -> assertThat(카테고리_조회_요청_응답.jsonPath().getList("data.name"))
                        .containsExactly("bachelor",
                                "scholarship",
                                "library",
                                "employment",
                                "national",
                                "student",
                                "industry_university",
                                "normal",
                                "department")
        );
    }

    /**
     * Given : 쿠링앱이 실행중이다
     * When : 학생 공지페이지 요청시
     * Then : 학생 공지 목록이 성공적으로 조회된다
     */
    @DisplayName("[v2] 학교 공지사항을 성공적으로 조회한다")
    @Test
    void look_up_notice_v2() {
        // when
        var 공지사항_조회_요청_응답 = 공지사항_조회_요청("stu");

        // then
        공지사항_조회_요청_응답_확인(공지사항_조회_요청_응답, "student");

        List<Boolean> graduatedList = 공지사항_조회_요청_응답.jsonPath().getList("data.graduated", Boolean.class);
        graduatedList.forEach(value -> assertThat(value).isNull());
    }

    /**
     * Given : 쿠링앱이 실행중이다
     * When : 컴퓨터공학부 공지 요청시
     * Then : 컴퓨터공학부 공지 목록이 성공적으로 조회된다
     */
    @DisplayName("[v2] 특정 학과의 중요 공지를 조회한다.")
    @Test
    void look_up_department_important_notice_v2() {
        // when
        var 학과_공지_조회_응답 = 페이지_번호와_함께_학과_공지사항_조회_요청("dep", DepartmentName.COMPUTER.getHostPrefix(), Boolean.TRUE, Boolean.FALSE, 0);

        // then
        학과_공지_조회_응답_확인(학과_공지_조회_응답, Boolean.TRUE, Boolean.FALSE);
    }

    /**
     * Given : 쿠링앱이 실행중이다
     * When : 컴퓨터공학부 공지 요청시
     * Then : 컴퓨터공학부 공지 목록이 성공적으로 조회된다
     */
    @DisplayName("[v2] 특정 학과의 일반 공지를 조회한다.")
    @Test
    void look_up_department_normal_notice_v2() {
        // when
        var 학과_공지_조회_응답 = 페이지_번호와_함께_학과_공지사항_조회_요청("dep", DepartmentName.COMPUTER.getHostPrefix(), Boolean.FALSE, Boolean.FALSE, 0);

        // then
        학과_공지_조회_응답_확인(학과_공지_조회_응답, Boolean.FALSE, Boolean.FALSE);
    }

    /**
     * Given : 쿠링앱이 실행중이다
     * When : 잘못된 카테고리를 요청시
     * Then : 실패 코드를 반환한다
     */
    @DisplayName("[v2] 잘못된 카테고리를 요청한다")
    @Test
    void invalid_category_request() {
        // when
        var 공지사항_조회_요청_응답 = 공지사항_조회_요청("invalid-type");

        // then
        공지사항_조회_요청_실패_응답_확인(공지사항_조회_요청_응답);
    }

    /**
     * Given : 쿠링앱이 실행중이다
     * When : 잘못된 페이지 넘버 요청시
     * Then : 실패 코드를 반환한다
     */
    @DisplayName("[v2] 잘못된 offset을 요청한다")
    @Test
    void invalid_offset_request() {
        // when
        var 공지사항_조회_요청_응답 = 페이지_번호와_함께_공지사항_조회_요청("student", -1);

        // then
        공지사항_조회_요청_실패_응답_확인(공지사항_조회_요청_응답);
    }

    /**
     * Given : 사전에 저장된 공지가 있다
     * When : 키워드로 검색하면
     * Then : 해당하는 공지들이 조회된다
     */
    @DisplayName("[v2] 키워드로 검색을 요청한다")
    @Test
    void search_notice_by_keyword() {
        // when
        var 공지_조회_응답 = 공지_조회_요청("subject contain student");

        // then
        공지_조회_응답_확인(공지_조회_응답);
    }

    /**
     * Given : 지난 집계 이후 공지들의 조회수가 늘어났고, 지난주 순위가 저장되어 있다
     * When : 이번 주 인기 공지를 집계한 뒤 조회하면
     * Then : 지난주가 아닌 이번 주 순위가, 누적 조회수가 아닌 늘어난 조회수가 높은 순으로 조회된다
     */
    @DisplayName("[v2] 한 주 동안 조회수가 가장 많이 늘어난 상위 5개 공지를 조회한다")
    @Test
    void look_up_weekly_top_notices() {
        // given
        LocalDate lastWeekStartDate = LocalDate.now(clock).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
        String today = LocalDate.now(clock) + " 00:00:00";
        List<Notice> notices = IntStream.rangeClosed(1, 6)
                .mapToObj(i -> new Notice("weekly_" + i, today, today, "weekly_subject_" + i,
                        CategoryName.BACHELOR, false, "https://www.example.com/" + i))
                .toList();
        noticeCommandPort.saveAllCategoryNotices(notices);

        // 지난 집계 시점의 누적 조회수 (기준값)
        LocalDateTime lastSnapshotAt = LocalDateTime.now(clock).minusWeeks(1);
        noticeRankingCommandPort.replaceViewSnapshots(List.of(
                new NoticeViewSnapshot(CategoryName.BACHELOR, "weekly_1", 1000, lastSnapshotAt),
                new NoticeViewSnapshot(CategoryName.BACHELOR, "weekly_2", 900, lastSnapshotAt),
                new NoticeViewSnapshot(CategoryName.BACHELOR, "weekly_3", 800, lastSnapshotAt),
                new NoticeViewSnapshot(CategoryName.BACHELOR, "weekly_4", 700, lastSnapshotAt),
                new NoticeViewSnapshot(CategoryName.BACHELOR, "weekly_5", 600, lastSnapshotAt),
                new NoticeViewSnapshot(CategoryName.BACHELOR, "weekly_6", 500, lastSnapshotAt)
        ));

        // 이번 주보다 증가분이 큰 지난주 순위. 최신 주의 순위만 조회되는지 확인한다
        noticeRankingCommandPort.saveWeeklyRankings(lastWeekStartDate, List.of(
                NoticeWeeklyRanking.builder()
                        .weekStartDate(lastWeekStartDate).ranking(1).noticeId(999L).articleId("last_week")
                        .subject("last_week_subject").categoryName(CategoryName.BACHELOR)
                        .postedDate(LocalDateTime.now(clock).minusWeeks(1)).url("https://www.example.com/last_week")
                        .viewCount(5000)
                        .build()
        ));

        noticeCommandPort.updateNoticeViewCounts(CategoryName.BACHELOR, Map.of(
                "weekly_1", 1010, "weekly_2", 960, "weekly_3", 830,
                "weekly_4", 750, "weekly_5", 620, "weekly_6", 540
        ));
        noticeWeeklyRankingUseCase.rankWeeklyTopNotices();

        // when
        var 주간_인기_공지_조회_응답 = 주간_인기_공지_조회_요청();

        // then
        주간_인기_공지_조회_응답_확인(
                주간_인기_공지_조회_응답,
                List.of("weekly_subject_2", "weekly_subject_4", "weekly_subject_6", "weekly_subject_3", "weekly_subject_5")
        );
    }

    /**
     * Given : 사전에 저장된 공지를 조회한다
     * When : 해당 공지에 댓글을 추가하면
     * Then : 성공적으로 댓글이 추가된다
     */
    @DisplayName("[v2] 공지에 댓글을 추가한다")
    @Test
    void add_comment_to_notice() {
        // given
        String accessToken = 사용자_로그인_되어_있음(USER_FCM_TOKEN, USER_EMAIL, USER_PASSWORD);
        var 공지_조회_응답 = 공지사항_조회_요청("stu");
        var id = 공지_조회_응답.jsonPath().getLong("data[0].id");

        // when
        var response = 공지에_댓글_추가(id, accessToken, "this is comment");

        // then
        assertThat(response.statusCode()).isEqualTo(HttpStatus.OK.value());
    }

    /**
     * Given : 사전에 저장된 공지를 조회한다
     * When : 잘못된 사용자가 해당 공지에 댓글을 추가하면
     * Then : 실패 응답을 반환한다
     */
    @DisplayName("[v2] 잘못된 토큰을 가진 사용자는 공지에 댓글을 추가할 수 없다")
    @Test
    void add_comment_to_notice_by_invalid_user() {
        // given
        var 공지_조회_응답 = 공지사항_조회_요청("stu");
        var id = 공지_조회_응답.jsonPath().getLong("data[0].id");

        // when
        var response = 공지에_댓글_추가(id, "INVALID_ACCESS_TOKEN", "this is comment");

        // then
        assertThat(response.statusCode()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
    }

    /**
     * Given : 사전에 저장된 공지를 조회한다
     * When : 해당 공지에 댓글을 추가한다
     * Then : 해당 공지 목록을 조회한다
     * Then : 성공적으로 댓글이 추가된것을 확인할 수 있다.
     */
    @DisplayName("[v2] 공지에 댓글을 추가하고 조회시 댓글 수가 정상적으로 조회된다")
    @Test
    void add_comment_to_notice_and_query() {
        // given
        String accessToken = 사용자_로그인_되어_있음(USER_FCM_TOKEN, USER_EMAIL, USER_PASSWORD);
        var 공지_조회_응답 = 공지사항_조회_요청("stu");
        var id = 공지_조회_응답.jsonPath().getLong("data[0].id");
        공지에_댓글_추가(id, accessToken, "this is comment1");
        공지에_댓글_추가(id, accessToken, "this is comment2");

        // when
        var response = 공지사항_조회_요청("stu");

        // then
        공지사항_댓글수_응답_확인(response, id, 2);
    }

    /**
     * Given : 사전에 저장된 공지와 댓글이 있다
     * When : 특정 대글에 대댓글을 추가한다
     * Then : 해당 공지 목록을 조회한다
     * Then : 성공적으로 대댓글이 추가된것 수를 확인할 수 있다.
     */
    @DisplayName("[v2] 공지의 댓글을 대댓글 추가시 댓글 수가 정상적으로 조회된다")
    @Test
    void add_reply_to_comment_and_query() {
        // given
        String accessToken = 사용자_로그인_되어_있음(USER_FCM_TOKEN, USER_EMAIL, USER_PASSWORD);
        var 공지_조회_응답 = 공지사항_조회_요청("stu");
        var id = 공지_조회_응답.jsonPath().getLong("data[0].id");
        공지에_댓글_추가(id, accessToken, "this is comment1");
        공지에_댓글_추가(id, accessToken, "this is comment2");

        // when
        var response1 = 공지의_댓글_조회(id, null, 10);

        // given
        long parentId = response1.jsonPath().getLong("data.comments[0].comment.id");
        공지에_댓글_추가(id, parentId, accessToken, "this is comment1 for parent");
        공지에_댓글_추가(id, parentId, accessToken, "this is comment2 for parent");
        공지에_댓글_추가(id, parentId, accessToken, "this is comment3 for parent");

        // when
        var response2 = 공지의_댓글_조회(id, null, 10);

        // then
        댓글_대댓글_확인(response1, response2);
    }

    /**
     * Given : 사전에 저장된 공지와 댓글 6개가 있다
     * When : 댓글 5개 조회시
     * Then : 성공적으로 5개를 조회하고, endCursor와 hasNext가 설정되어 반환된다
     */
    @DisplayName("[v2] 공지의 댓글을 커서 기반의 조회로 확인한다")
    @Test
    void get_cursor_based_look_up() {
        // given
        String accessToken = 사용자_로그인_되어_있음(USER_FCM_TOKEN, USER_EMAIL, USER_PASSWORD);
        var 공지_조회_응답 = 공지사항_조회_요청("stu");
        var id = 공지_조회_응답.jsonPath().getLong("data[0].id");
        공지에_댓글_추가(id, accessToken, "this is comment1");
        공지에_댓글_추가(id, accessToken, "this is comment2");
        공지에_댓글_추가(id, accessToken, "this is comment3");
        공지에_댓글_추가(id, accessToken, "this is comment4");
        공지에_댓글_추가(id, accessToken, "this is comment5");
        공지에_댓글_추가(id, accessToken, "this is comment6");

        // when
        var response = 공지의_댓글_조회(id, null, 5);

        // then
        댓글_확인(response, 5, "5", true);

        // when
        Long nextCursor = Long.parseLong(response.jsonPath().getString("data.endCursor")) + 1;
        var response2 = 공지의_댓글_조회(id, nextCursor, 5);

        // then
        댓글_확인(response2, 1, null, false);
    }

    /**
     * Given : 가입된 사용자가 작성한 댓글과 대댓글이 있다.
     * When : 로그인 유저가 조회시
     * Then : 성공적으로 조회하고, 그중 나의 댓글임을 확인할 수 있다.
     */
    @DisplayName("[v2] 로그인 한 사용자는 대글 조회시 자신의 댓글을 다른 댓글과 구별할 수 있다")
    @Test
    void get_cursor_based_look_up_by_login_user() {
        // given
        var 공지_조회_응답 = 공지사항_조회_요청("stu");
        var id = 공지_조회_응답.jsonPath().getLong("data[0].id");

        사용자_회원가입_요청(USER_FCM_TOKEN, NEW_EMAIL, USER_PASSWORD);
        String bearerToken = 로그인_요청(USER_FCM_TOKEN, NEW_EMAIL, USER_PASSWORD).jsonPath().getString("data.accessToken");

        공지에_댓글_추가(id, bearerToken, "this is login user comment");
        공지에_댓글_추가(id, 1L, bearerToken, "this is child comment1");
        공지에_댓글_추가(id, 1L, bearerToken, "this is child comment2");

        // when
        var response = 로그인_사용자_댓글_조회(bearerToken, id);

        // then
        assertAll(
                () -> assertThat(response.jsonPath().getList("data.comments").size()).isEqualTo(1),
                () -> assertThat(response.jsonPath().getList("data.comments[0].subComments").size()).isEqualTo(2),
                () -> assertThat(response.jsonPath().getBoolean("data.comments[0].comment.isMine")).isTrue(),
                () -> assertThat(response.jsonPath().getBoolean("data.comments[0].subComments[0].isMine")).isTrue(),
                () -> assertThat(response.jsonPath().getBoolean("data.comments[0].subComments[1].isMine")).isTrue()
        );
    }

    /**
     * Given : 사전에 저장된 공지와 댓글이 있다
     * When : 특정 대글을 수정하면
     * Then : 성공적으로 대댓글이 수정된다
     */
    @DisplayName("[v2] 공지의 댓글을 수정할 수 있다")
    @Test
    void edit_comment_and_query() {
        // given
        String accessToken = 사용자_로그인_되어_있음(USER_FCM_TOKEN, USER_EMAIL, USER_PASSWORD);
        var noticeId = 공지사항_조회_요청("stu").jsonPath().getLong("data[0].id");
        공지에_댓글_추가(noticeId, accessToken, "this is comment");

        long commentId = 공지의_댓글_조회(noticeId, null, 5)
                .jsonPath()
                .getLong("data.comments[0].comment.id");

        // given
        공지에_댓글_수정(noticeId, commentId, accessToken, "this is edited comment");

        // then
        assertThat(
                공지의_댓글_조회(noticeId, null, 5)
                        .jsonPath()
                        .getString("data.comments[0].comment.content")
        ).isEqualTo("this is edited comment");
    }

    /**
     * Given : 사전에 저장된 공지와 댓글이 있다
     * When : 특정 대글을 삭제하면
     * Then : 성공적으로 대댓글이 삭제된다
     */
    @DisplayName("[v2] 공지의 댓글을 삭제할 수 있다")
    @Test
    void delete_comment() {
        // given
        String accessToken = 사용자_로그인_되어_있음(USER_FCM_TOKEN, USER_EMAIL, USER_PASSWORD);
        var noticeId = 공지사항_조회_요청("stu").jsonPath().getLong("data[0].id");
        공지에_댓글_추가(noticeId, accessToken, "this is comment");

        long commentId = 공지의_댓글_조회(noticeId, null, 5)
                .jsonPath()
                .getLong("data.comments[0].comment.id");

        // given
        댓글_삭제(accessToken, noticeId, commentId);

        // then
        assertThat(
                공지의_댓글_조회(noticeId, null, 5)
                        .jsonPath()
                        .getList("data.comments")
                        .size()
        ).isZero();
    }


    @DisplayName("[v2] 사용자는 자신이 작성한 댓글이 아니면 삭제할 수 없다.")
    @Test
    void add_comment_to_notice_by_different_user() {
        // given
        String userAccessToken1 = 사용자_로그인_되어_있음(USER_FCM_TOKEN, USER_EMAIL, USER_PASSWORD);
        var noticeId = 공지사항_조회_요청("stu").jsonPath().getLong("data[0].id");
        공지에_댓글_추가(noticeId, userAccessToken1, "this is comment");
        UserStep.로그아웃_요청(USER_FCM_TOKEN, userAccessToken1);

        long commentId = 공지의_댓글_조회(noticeId, null, 5)
                .jsonPath()
                .getLong("data.comments[0].comment.id");

        //given 새로운 사용자 로그인
        UserStep.사용자_회원가입_요청(USER_FCM_TOKEN, NEW_EMAIL, "123456");
        String accessToken2 = 사용자_로그인_되어_있음(USER_FCM_TOKEN, NEW_EMAIL, "123456");


        // when
        var 댓글_삭제_응답 = 댓글_삭제(accessToken2, noticeId, commentId);

        // then
        assertThat(댓글_삭제_응답.statusCode()).isEqualTo(HttpStatus.NOT_FOUND.value());
    }

    @DisplayName("[v2] 금칙어가 포함된 댓글을 작성할 수 없다.")
    @Test
    void comment_validation_test() {
        // given
        String accessToken = 사용자_로그인_되어_있음(USER_FCM_TOKEN, USER_EMAIL, USER_PASSWORD);
        var 공지_조회_응답 = 공지사항_조회_요청("stu");
        var id = 공지_조회_응답.jsonPath().getLong("data[0].id");

        // when
        var response1 = 공지에_댓글_추가(id, accessToken, "욕설 ㅂㅅ 이포함된 댓글입니다.");
        var response2 = 공지에_댓글_추가(id, accessToken, "욕설 병신 이포함된 댓글입니다.");
        var response3 = 공지에_댓글_추가(id, accessToken, "욕설 병신이포함된 댓글입니다.");
        var response4 = 공지에_댓글_추가(id, accessToken, "정상 댓글입니다.");

        // then
        assertAll(
                () -> assertThat(response1.statusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY.value()),
                () -> assertThat(response2.statusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY.value()),
                () -> assertThat(response3.statusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY.value()),
                () -> assertThat(response4.statusCode()).isEqualTo(HttpStatus.OK.value())
        );
    }


    @DisplayName("[v2] 화이트리스트에 포함된 단어가 있으면 금칙어가 포함되어도 댓글 작성이 가능하다.")
    @Test
    void comment_whitelist_allows_badword() {
        // given
        String accessToken = 사용자_로그인_되어_있음(USER_FCM_TOKEN, USER_EMAIL, USER_PASSWORD);
        var 공지_조회_응답 = 공지사항_조회_요청("stu");
        var id = 공지_조회_응답.jsonPath().getLong("data[0].id");

        var response1 = 공지에_댓글_추가(id, accessToken, "금칙어 우회 가능한 시발자동차 가 포함된 댓글입니다.");
        var response2 = 공지에_댓글_추가(id, accessToken, "금칙어 우회 가능한 시발자동차가포함된 댓글입니다.");
        var response3 = 공지에_댓글_추가(id, accessToken, "금칙어 우회 가능한 시발점 이 포함된 댓글입니다.");
        var response4 = 공지에_댓글_추가(id, accessToken, "금칙어 우회 가능한 시발점이포함된 댓글입니다.");

        // then
        assertAll(
                () -> assertThat(response1.statusCode()).isEqualTo(HttpStatus.OK.value()),
                () -> assertThat(response2.statusCode()).isEqualTo(HttpStatus.OK.value()),
                () -> assertThat(response3.statusCode()).isEqualTo(HttpStatus.OK.value()),
                () -> assertThat(response4.statusCode()).isEqualTo(HttpStatus.OK.value())
        );
    }

    @DisplayName("[v2] 포함된 여러 금칙어 중 하나라도 화이트리스트에 없는 경우 댓글 작성이 불가하다.")
    @Test
    void comment_multiple_whitelist_words_test() {
        // given
        String accessToken = 사용자_로그인_되어_있음(USER_FCM_TOKEN, USER_EMAIL, USER_PASSWORD);
        var 공지_조회_응답 = 공지사항_조회_요청("stu");
        var id = 공지_조회_응답.jsonPath().getLong("data[0].id");

        var response1 = 공지에_댓글_추가(id, accessToken, "금칙어 우회 불가능한 시발자동차 시발 가 포함된 댓글입니다.");
        var response2 = 공지에_댓글_추가(id, accessToken, "금칙어 우회 불가능한 시발점시발가포함된 댓글입니다.");

        // then
        assertAll(
                () -> assertThat(response1.statusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY.value()),
                () -> assertThat(response2.statusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY.value())
        );
    }

    /**
     * Given : 사전에 저장된 공지와 원댓글 3개, 답글 3개가 있다
     * When : 댓글을 삭제하면
     * Then : 댓글의 답글들도 같이 삭제된다.
     */
    @DisplayName("[v2] 댓글 삭제 시 답글들도 함께 삭제된다.")
    @Test
    void delete_parent_comment_with_sub_comments() {
        //given - 사용자 로그인
        String accessToken = 사용자_로그인_되어_있음(USER_FCM_TOKEN, USER_EMAIL, USER_PASSWORD);

        var 공지_조회_응답 = 공지사항_조회_요청("stu");
        var noticeId = 공지_조회_응답.jsonPath().getLong("data[0].id");

        //댓글 추가
        공지에_댓글_추가(noticeId, accessToken, "삭제될 원댓글");

        //원댓글 ID 조회
        var 댓글_목록_응답 = 공지의_댓글_조회(noticeId, null, 10);
        long parentCommentId = 댓글_목록_응답.jsonPath().getLong("data.comments[0].comment.id"); //3번째 추가.

        //답글 3개 추가
        공지에_댓글_추가(noticeId, parentCommentId, accessToken, "답글 1");
        공지에_댓글_추가(noticeId, parentCommentId, accessToken, "답글 2");
        공지에_댓글_추가(noticeId, parentCommentId, accessToken, "답글 3");

        var 삭제_전_응답 = 공지사항_조회_요청("stu");
        long 삭제_전_댓글_수 = 삭제_전_응답.jsonPath().getLong("data[0].commentCount");

        //when - 댓글 삭제(댓글 1건 + 답글 3건 총 4건 삭제)
        댓글_삭제(accessToken, noticeId, parentCommentId);

        //then - 삭제 후 공지 목록 조회
        var 삭제_후_응답 = 공지사항_조회_요청("stu");
        long 삭제_후_댓글_수 = 삭제_후_응답.jsonPath().getLong("data[0].commentCount");

        // 공지의 댓글 목록 조회 시에도 두건만 나와야 함(기존 6건 - 4건 = 2건)
        var 삭제_후_댓글_목록 = 공지의_댓글_조회(noticeId, null, 10);
        int 실제_조회된_댓글_수 = 삭제_후_댓글_목록.jsonPath().getList("data.comments").size();

        assertAll(
                () -> assertThat(삭제_전_댓글_수).isEqualTo(4),
                () -> assertThat(삭제_후_댓글_수).isZero(),
                () -> assertThat(실제_조회된_댓글_수).isZero()
        );
    }
}
