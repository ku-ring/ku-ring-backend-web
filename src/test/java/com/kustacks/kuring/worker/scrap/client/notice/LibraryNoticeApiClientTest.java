package com.kustacks.kuring.worker.scrap.client.notice;

import com.kustacks.kuring.common.exception.InternalLogicException;
import com.kustacks.kuring.common.utils.converter.LibraryNoticeDtoToCommonFormatDtoConverter;
import com.kustacks.kuring.notice.domain.CategoryName;
import com.kustacks.kuring.worker.scrap.client.notice.property.LibraryNoticeProperties;
import com.kustacks.kuring.worker.update.notice.dto.response.CommonNoticeFormatDto;
import org.assertj.core.api.ThrowableAssert;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@DisplayName("클라이언트 : 도서관 공지")
class LibraryNoticeApiClientTest {

    private static final String URL = "https://library.konkuk.ac.kr/notices";

    private LibraryNoticeApiClient client;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        client = new LibraryNoticeApiClient(new LibraryNoticeDtoToCommonFormatDtoConverter(),
                new LibraryNoticeProperties(URL));
        RestTemplate restTemplate = (RestTemplate) ReflectionTestUtils.getField(client, "restTemplate");
        server = MockRestServiceServer.createServer(restTemplate);
    }

    @Test
    @DisplayName("모든 요청에 브라우저 헤더를 포함하고 1,000건씩 전체 공지를 조회한다")
    void success() {
        // given
        expectPage(0, 1001, 0, 1000);
        expectPage(1000, 1001, 1000, 1);

        // when
        List<CommonNoticeFormatDto> notices = client.request(CategoryName.LIBRARY);

        // then
        assertThat(notices).extracting(CommonNoticeFormatDto::getArticleId)
                .containsExactlyElementsOf(IntStream.rangeClosed(0, 1000).mapToObj(String::valueOf).toList());
        server.verify();
    }

    @Test
    @DisplayName("응답이 요청 건수보다 적으면 실제 수집한 건수부터 다음 페이지를 조회한다")
    void request_from_actual_offset() {
        // given
        expectPage(0, 4, 0, 2);
        expectPage(2, 4, 2, 1);
        expectPage(3, 4, 3, 1);

        // when
        List<CommonNoticeFormatDto> notices = client.request(CategoryName.LIBRARY);

        // then
        assertThat(notices).extracting(CommonNoticeFormatDto::getArticleId).containsExactly("0", "1", "2", "3");
        server.verify();
    }

    @Test
    @DisplayName("수집 도중 빈 페이지가 오면 예외가 발생한다")
    void fail_by_empty_page() {
        // given
        expectPage(0, 2, 0, 1);
        expectPage(1, 2, 1, 0);

        // when
        ThrowableAssert.ThrowingCallable actual = () -> client.request(CategoryName.LIBRARY);

        // then
        assertThatThrownBy(actual).isInstanceOf(InternalLogicException.class);
        server.verify();
    }

    @Test
    @DisplayName("서로 다른 페이지에 같은 공지가 있으면 예외가 발생한다")
    void fail_by_duplicate_notice() {
        // given
        expectPage(0, 2, 0, 1);
        expectPage(1, 2, 0, 1);

        // when
        ThrowableAssert.ThrowingCallable actual = () -> client.request(CategoryName.LIBRARY);

        // then
        assertThatThrownBy(actual).isInstanceOf(InternalLogicException.class);
        server.verify();
    }

    private void expectPage(int offset, int totalCount, int firstId, int size) {
        String notices = IntStream.range(firstId, firstId + size)
                .mapToObj(id -> "{\"id\":\"" + id + "\"}")
                .collect(Collectors.joining(","));
        String response = """
                {"success":true,"data":{"totalCount":%d,"list":[%s]}}
                """.formatted(totalCount, notices);

        server.expect(requestTo(URL + "?offset=" + offset + "&max=1000"))
                .andExpect(header(HttpHeaders.ACCEPT, "application/json, text/plain, */*"))
                .andExpect(header(HttpHeaders.REFERER, "https://library.konkuk.ac.kr/"))
                .andExpect(header(HttpHeaders.USER_AGENT, startsWith("Mozilla/5.0")))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
    }
}
