package com.kustacks.kuring.worker.scrap.client.notice;

import com.kustacks.kuring.notice.domain.CategoryName;
import com.kustacks.kuring.common.exception.code.ErrorCode;
import com.kustacks.kuring.common.exception.InternalLogicException;
import com.kustacks.kuring.common.utils.converter.DtoConverter;
import com.kustacks.kuring.common.utils.converter.LibraryNoticeDtoToCommonFormatDtoConverter;
import com.kustacks.kuring.worker.scrap.client.notice.property.LibraryNoticeProperties;
import com.kustacks.kuring.worker.update.notice.dto.response.CommonNoticeFormatDto;
import com.kustacks.kuring.worker.update.notice.dto.response.LibraryNoticeDto;
import com.kustacks.kuring.worker.update.notice.dto.response.LibraryNoticeResponseDto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Slf4j
@Component
public class LibraryNoticeApiClient implements NoticeApiClient<CommonNoticeFormatDto, CategoryName> {

    private static final int PAGE_SIZE = 1000;
    private static final int LIBRARY_REQUEST_TIMEOUT = 30000; // 30초

    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.0.0 Safari/537.36";

    private final DtoConverter dtoConverter;
    private final RestTemplate restTemplate;
    private final LibraryNoticeProperties libraryNoticeProperties;

    public LibraryNoticeApiClient(LibraryNoticeDtoToCommonFormatDtoConverter dtoConverter, LibraryNoticeProperties libraryNoticeProperties) {
        this.dtoConverter = dtoConverter;
        this.restTemplate = createRestTemplate();
        this.libraryNoticeProperties = libraryNoticeProperties;
    }

    @Override
    public List<CommonNoticeFormatDto> request(CategoryName categoryName) throws InternalLogicException {
        List<LibraryNoticeDto> libraryNoticeDtoList = scrapLibraryNoticeDtos();
        return convertToCommonFormatDto(libraryNoticeDtoList);
    }

    @Override
    public List<CommonNoticeFormatDto> requestAll(CategoryName categoryName) throws InternalLogicException {
        return Collections.emptyList();
    }

    @Override
    public CommonNoticeFormatDto requestSinglePageWithUrl(CategoryName noticeInfo, String url) {
        throw new InternalLogicException(ErrorCode.NOTICE_SCRAPER_CANNOT_PARSE);
    }

    // 공용 RestTemplate에는 타임아웃이 없어, 도서관이 응답하지 않으면 공지 수집 스레드가 계속 점유되므로 별도로 생성한다
    private RestTemplate createRestTemplate() {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(LIBRARY_REQUEST_TIMEOUT);
        requestFactory.setReadTimeout(LIBRARY_REQUEST_TIMEOUT);
        return new RestTemplate(requestFactory);
    }

    private List<LibraryNoticeDto> scrapLibraryNoticeDtos() {
        HttpEntity<Void> request = new HttpEntity<>(createLibraryNoticeRequestHeader());
        List<LibraryNoticeDto> notices = new ArrayList<>();
        Set<String> articleIds = new HashSet<>();
        int totalCount = 0;

        do {
            int offset = notices.size();
            String url = buildUrl(libraryNoticeProperties.requestUrl(), offset, PAGE_SIZE);
            LibraryNoticeResponseDto response = restTemplate
                    .exchange(url, HttpMethod.GET, request, LibraryNoticeResponseDto.class)
                    .getBody();

            validateResponse(offset, response);
            if (offset == 0) {
                totalCount = response.getTotalCount();
            }

            validatePage(response, totalCount, offset, articleIds);
            notices.addAll(response.getList());
        } while (notices.size() < totalCount);

        return notices;
    }

    // 일부만 수집된 목록으로 동기화하면 누락된 기존 공지가 삭제될 수 있다.
    private void validatePage(LibraryNoticeResponseDto response, int totalCount, int offset, Set<String> articleIds) {
        List<LibraryNoticeDto> page = response.getList();
        if (response.getTotalCount() != totalCount || page.isEmpty() || page.size() > totalCount - offset) {
            log.error("도서관 공지 수집 건수가 일치하지 않습니다. offset={}, totalCount={}, pageSize={}",
                    offset, totalCount, page.size());
            throw new InternalLogicException(ErrorCode.LIB_BAD_RESPONSE);
        }
        for (LibraryNoticeDto notice : page) {
            if (notice == null || notice.getId() == null || notice.getId().isBlank() || !articleIds.add(notice.getId())) {
                log.error("도서관 공지 ID가 누락되거나 중복되었습니다. offset={}", offset);
                throw new InternalLogicException(ErrorCode.LIB_BAD_RESPONSE);
            }
        }
    }

    private HttpHeaders createLibraryNoticeRequestHeader() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.ACCEPT, "application/json, text/plain, */*");
        headers.set(HttpHeaders.REFERER, "https://library.konkuk.ac.kr/");
        headers.set(HttpHeaders.USER_AGENT, USER_AGENT);
        return headers;
    }

    private String buildUrl(String url, int offset, int max) {
        return UriComponentsBuilder.fromUriString(url)
                .queryParam("offset", offset)
                .queryParam("max", max)
                .build().toString();
    }

    private List<CommonNoticeFormatDto> convertToCommonFormatDto(List<LibraryNoticeDto> libraryNoticeDtoList) {
        return libraryNoticeDtoList.stream()
                .map(dto -> (CommonNoticeFormatDto) dtoConverter.convert(dto))
                .toList();
    }

    private void validateResponse(int offset, LibraryNoticeResponseDto libraryNoticeResponseDto) {
        if (libraryNoticeResponseDto == null) {
            log.error("도서관 공지 응답의 body가 없습니다. offset={}", offset);
            throw new InternalLogicException(ErrorCode.LIB_CANNOT_PARSE_JSON);
        }

        if (!libraryNoticeResponseDto.isSuccess() || libraryNoticeResponseDto.getData() == null
                || libraryNoticeResponseDto.getList() == null) {
            log.error("도서관 공지 응답이 올바르지 않습니다. offset={}", offset);
            throw new InternalLogicException(ErrorCode.LIB_BAD_RESPONSE);
        }
    }
}

