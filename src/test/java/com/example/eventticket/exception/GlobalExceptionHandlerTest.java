package com.example.eventticket.exception;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.Min;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;
import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    private MockMvc mockMvc;

    @BeforeAll
    static void setUpValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        validatorFactory.close();
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new DummyController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void missingServletRequestParameterReturns400InvalidRequest() throws Exception {
        mockMvc.perform(get("/test/missing-parameter"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Required parameter 'required' is missing"))
                .andExpect(jsonPath("$.path").value("/test/missing-parameter"))
                .andExpect(jsonPath("$.timestamp").isString())
                .andExpect(jsonPath("$.fieldErrors.length()").value(0));
    }

    @Test
    void typeMismatchReturns400InvalidRequest() throws Exception {
        mockMvc.perform(get("/test/type-mismatch").param("number", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'number'"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(0));
    }

    @Test
    void constraintViolationReturns400WithFieldFromPropertyPath() throws Exception {
        mockMvc.perform(get("/test/constraint-violation"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(1))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("count"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Count must be at least 1"));
    }

    @Test
    void unreadableJsonBodyReturns400InvalidRequest() throws Exception {
        mockMvc.perform(post("/test/json").contentType(MediaType.APPLICATION_JSON).content("{\"a\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(0));
    }

    @Test
    void badRequestExceptionReturns400BadRequest() throws Exception {
        mockMvc.perform(get("/test/bad-request"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.message").value("Bad input"))
                .andExpect(jsonPath("$.path").value("/test/bad-request"));
    }

    @Test
    void unauthorizedExceptionReturns401() throws Exception {
        mockMvc.perform(get("/test/unauthorized"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Token rejected"));
    }

    @Test
    void resourceNotFoundReturns404() throws Exception {
        mockMvc.perform(get("/test/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Thing not found"))
                .andExpect(jsonPath("$.path").value("/test/not-found"));
    }

    @Test
    void conflictExceptionReturns409() throws Exception {
        mockMvc.perform(get("/test/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Already exists"));
    }

    @Test
    void optimisticLockFailureReturns409ConcurrencyConflict() throws Exception {
        mockMvc.perform(get("/test/optimistic"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("CONCURRENCY_CONFLICT"))
                .andExpect(jsonPath("$.message")
                        .value("The resource was modified by another request. Please try again."))
                .andExpect(jsonPath("$.fieldErrors.length()").value(0));
    }

    @Test
    void dataIntegrityViolationReturns409WithoutLeakingDatabaseDetails() throws Exception {
        mockMvc.perform(get("/test/data-integrity"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("The request conflicts with existing data"))
                .andExpect(content().string(not(containsString("duplicate key value"))));
    }

    @Test
    void noResourceFoundReturns404() throws Exception {
        mockMvc.perform(get("/test/no-resource"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Resource not found"))
                .andExpect(jsonPath("$.path").value("/test/no-resource"));
    }

    @Test
    void responseStatusExceptionUsesReasonAndFallsBackForUnknownStatus() throws Exception {
        mockMvc.perform(get("/test/response-status-with-reason"))
                .andExpect(status().is(499))
                .andExpect(jsonPath("$.status").value(499))
                .andExpect(jsonPath("$.code").value("REQUEST_FAILED"))
                .andExpect(jsonPath("$.message").value("Custom failure"))
                .andExpect(jsonPath("$.path").value("/test/response-status-with-reason"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(0));
    }

    @Test
    void responseStatusExceptionWithoutReasonUsesHttpStatusReasonPhrase() throws Exception {
        mockMvc.perform(get("/test/response-status-without-reason"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502))
                .andExpect(jsonPath("$.code").value("BAD_GATEWAY"))
                .andExpect(jsonPath("$.message").value("Bad Gateway"));
    }

    @Test
    void unexpectedExceptionReturnsGeneric500WithoutLeakingDetails() throws Exception {
        mockMvc.perform(get("/test/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"))
                .andExpect(jsonPath("$.path").value("/test/unexpected"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(0))
                .andExpect(content().string(not(containsString("sensitive internal detail"))));
    }

    @Test
    void methodNotSupportedReturns405() throws Exception {
        mockMvc.perform(post("/test/only-get"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.message").value("HTTP method 'POST' is not supported for this endpoint"));
    }

    @Test
    void unsupportedMediaTypeReturns415() throws Exception {
        mockMvc.perform(post("/test/json").contentType(MediaType.TEXT_PLAIN).content("hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"))
                .andExpect(jsonPath("$.message").value("Content type is not supported. Use application/json"));
    }

    static class SampleBean {

        @Min(value = 1, message = "Count must be at least 1")
        private final int count;

        SampleBean(int count) {
            this.count = count;
        }

        public int getCount() {
            return count;
        }
    }

    @RestController
    static class DummyController {

        @GetMapping("/test/missing-parameter")
        String missingParameter(@RequestParam String required) {
            return required;
        }

        @GetMapping("/test/type-mismatch")
        String typeMismatch(@RequestParam int number) {
            return String.valueOf(number);
        }

        @GetMapping("/test/constraint-violation")
        void constraintViolation() {
            Set<ConstraintViolation<SampleWrapper>> violations = validator.validate(new SampleWrapper());
            throw new ConstraintViolationException(violations);
        }

        @GetMapping("/test/bad-request")
        void badRequest() {
            throw new BadRequestException("Bad input");
        }

        @GetMapping("/test/unauthorized")
        void unauthorized() {
            throw new UnauthorizedException("Token rejected");
        }

        @GetMapping("/test/not-found")
        void notFound() {
            throw new ResourceNotFoundException("Thing not found");
        }

        @GetMapping("/test/conflict")
        void conflict() {
            throw new ConflictException("Already exists");
        }

        @GetMapping("/test/optimistic")
        void optimistic() {
            throw new OptimisticLockingFailureException("stale version");
        }

        @GetMapping("/test/data-integrity")
        void dataIntegrity() {
            throw new DataIntegrityViolationException("duplicate key value violates unique constraint");
        }

        @GetMapping("/test/no-resource")
        void noResource() throws NoResourceFoundException {
            throw new NoResourceFoundException(HttpMethod.GET, "/test/no-resource", "No static resource");
        }

        @GetMapping("/test/response-status-with-reason")
        void responseStatusWithReason() {
            throw new ResponseStatusException(HttpStatusCode.valueOf(499), "Custom failure");
        }

        @GetMapping("/test/response-status-without-reason")
        void responseStatusWithoutReason() {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
        }

        @GetMapping("/test/unexpected")
        void unexpected() {
            throw new RuntimeException("sensitive internal detail");
        }

        @GetMapping("/test/only-get")
        String onlyGet() {
            return "ok";
        }

        @PostMapping(value = "/test/json", consumes = MediaType.APPLICATION_JSON_VALUE)
        String json(@RequestBody Map<String, Object> body) {
            return "ok";
        }
    }

    static class SampleWrapper {

        @Valid
        private final SampleBean sample = new SampleBean(0);

        public SampleBean getSample() {
            return sample;
        }
    }
}
