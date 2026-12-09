package io.elasticore.springboot3.validation;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What a page or sort out of bounds throws (PageableObject, SortCheck): the
 * generated API errors answer it with 400; where no handler takes it - the
 * generated one switched off, a controller outside its package, an
 * application that keeps the code 2.x generates - Spring still answers 400,
 * not 500 (issue 486). A catch-all handler of the application's still
 * answers it its own way: Spring tries the handlers before the status.
 */
public class BadRequestExceptionTest {

    @RestController
    public static class Pages {
        @GetMapping("/page")
        public String page() {
            throw new BadRequestException("pageSize must be at most 100, not 1000");
        }
    }

    @RestControllerAdvice
    public static class CatchAll {
        @ExceptionHandler(Exception.class)
        public ResponseEntity<String> any(Exception e) {
            return ResponseEntity.status(500).body("internal");
        }
    }

    @Test
    public void withoutAHandlerItIsA400() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new Pages()).build();
        mvc.perform(get("/page")).andExpect(status().isBadRequest());
    }

    @Test
    public void aCatchAllHandlerStillAnswersIt() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new Pages())
                .setControllerAdvice(new CatchAll())
                .build();
        mvc.perform(get("/page")).andExpect(status().isInternalServerError());
    }
}
