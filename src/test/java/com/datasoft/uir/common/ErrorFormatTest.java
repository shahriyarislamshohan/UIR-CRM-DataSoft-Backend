package com.datasoft.uir.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.datasoft.uir.IntegrationTest;
import com.datasoft.uir.common.error.ApiException;
import com.datasoft.uir.common.error.ErrorCode;
import com.datasoft.uir.common.paging.PageQuery;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.Order;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@ExtendWith(OutputCaptureExtension.class)
@Import(ErrorFormatTest.Pages.class)
class ErrorFormatTest extends IntegrationTest {

    private static final String SECRET = "SELECT secret FROM app_user";

    @Autowired
    MockMvc mvc;

    @ParameterizedTest
    @EnumSource(ErrorCode.class)
    void everyExpectedErrorHasTheFormat(ErrorCode code) throws Exception {
        expectError(mvc.perform(get("/test/expected/" + code)), code.status().value(), code)
                .andExpect(jsonPath("$.detail").value("A text for the user"));
    }

    @ParameterizedTest
    @CsvSource({
            "GET, /test/no-such-page, 404, NOT_FOUND",
            "DELETE, /test/form, 405, METHOD_NOT_ALLOWED",
            "GET, /test/number/abc, 400, INVALID_INPUT",
            "GET, /test/changed, 409, STALE_DATA",
            "GET, /test/stopped, 409, STALE_DATA",
            "GET, /test/denied, 403, FORBIDDEN",
            "GET, /test/broken, 500, SERVER_ERROR"})
    void errorsOfSpringAndJavaHaveTheSameFormat(HttpMethod method, String path, int status, ErrorCode code) throws Exception {
        expectError(mvc.perform(request(method, path)), status, code);
    }

    @Test
    void aWrongFieldIsNamed() throws Exception {
        expectError(mvc.perform(post("/test/form").contentType(MediaType.APPLICATION_JSON).content("{\"title\":\" \"}")),
                400, ErrorCode.INVALID_INPUT)
                .andExpect(jsonPath("$.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("title"))
                .andExpect(jsonPath("$.fieldErrors[0].message").isNotEmpty());
    }

    @Test
    void brokenJsonAndWrongTypeAreRefused() throws Exception {
        expectError(mvc.perform(post("/test/form").contentType(MediaType.APPLICATION_JSON).content("{" + SECRET)),
                400, ErrorCode.INVALID_INPUT);
        expectError(mvc.perform(post("/test/form").contentType(MediaType.TEXT_PLAIN).content("x")), 415, ErrorCode.UNSUPPORTED_TYPE);
    }

    @Test
    void aPageHasAtMost100Rows() throws Exception {
        mvc.perform(get("/test/page?size=100")).andExpect(status().isOk()).andExpect(content().string("0 100"));
        mvc.perform(get("/test/page")).andExpect(content().string("0 20"));
        expectError(mvc.perform(get("/test/page?size=101")), 400, ErrorCode.INVALID_INPUT)
                .andExpect(jsonPath("$.fieldErrors[0].field").value("size"));
        expectError(mvc.perform(get("/test/page?page=abc")), 400, ErrorCode.INVALID_INPUT)
                .andExpect(jsonPath("$.fieldErrors[0].field").value("page"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("This value is not right."));
    }

    @Test
    void anErrorBeforeSpringMvcIsNotShownAsLoggedOut() throws Exception {
        expectError(mvc.perform(get("/error").with(request -> {
            request.setDispatcherType(DispatcherType.ERROR);
            request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 500);
            request.setAttribute(RequestDispatcher.ERROR_EXCEPTION, new IllegalStateException(SECRET));
            return request;
        })), 500, ErrorCode.SERVER_ERROR);
        expectError(mvc.perform(get("/error")), 401, ErrorCode.NOT_LOGGED_IN);
    }

    @Test
    void withoutLoginTheAnswerIs401() throws Exception {
        expectError(mvc.perform(get("/api/v1/tickets")), 401, ErrorCode.NOT_LOGGED_IN);
    }

    @Test
    @WithMockUser
    void withLoginAClosedPathIs403() throws Exception {
        // No line in SecurityConfig opens this path, so it must be closed by itself.
        expectError(mvc.perform(get("/api/v1/forgotten-path")), 403, ErrorCode.FORBIDDEN);
    }

    @Test
    @WithMockUser
    void withoutCsrfTokenTheAnswerIs403() throws Exception {
        expectError(mvc.perform(post("/api/v1/tickets")), 403, ErrorCode.FORBIDDEN);
    }

    /** Someone tells the number of the answer, and the administrator finds the error in the log. */
    @Test
    @WithMockUser
    void theNumberOfTheAnswerIsInTheLog(CapturedOutput output) throws Exception {
        String number = mvc.perform(get("/test/broken")).andExpect(status().is(500)).andReturn().getResponse().getHeader("X-Request-Id");
        assertThat(number).isNotBlank();
        assertThat(output.getAll().lines().filter(line -> line.contains("Unexpected error"))).singleElement().asString().contains("[" + number + "]");
    }

    private static ResultActions expectError(ResultActions answer, int status, ErrorCode code) throws Exception {
        return answer.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.title").value(code.title()))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code.name()))
                .andExpect(jsonPath("$.detail").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors").isArray())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .doesNotContain("SELECT", "Exception", "java.", "trace"));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Pages {

        @Bean
        @Order(0)
        SecurityFilterChain openTestPages(HttpSecurity http) throws Exception {
            return http.securityMatcher("/test/**").csrf(csrf -> csrf.ignoringRequestMatchers("/test/**"))
                    .authorizeHttpRequests(requests -> requests.anyRequest().permitAll()).build();
        }

        @RestController
        static class TestController {

            record Form(@NotBlank String title) {
            }

            @GetMapping("/test/expected/{code}")
            void expected(@PathVariable ErrorCode code) {
                throw new ApiException(code, "A text for the user");
            }

            @PostMapping("/test/form")
            void form(@Valid @RequestBody Form form) {
            }

            @GetMapping("/test/page")
            String page(@Valid PageQuery paging) {
                return paging.page() + " " + paging.size();
            }

            @GetMapping("/test/number/{number}")
            void number(@PathVariable int number) {
            }

            @GetMapping("/test/stopped")
            void stopped() {
                throw new CannotAcquireLockException(SECRET);
            }

            @GetMapping("/test/changed")
            void changed() {
                throw new OptimisticLockingFailureException(SECRET);
            }

            @GetMapping("/test/denied")
            void denied() {
                throw new AccessDeniedException(SECRET);
            }

            @GetMapping("/test/broken")
            void broken() {
                throw new IllegalStateException(SECRET);
            }
        }
    }
}
