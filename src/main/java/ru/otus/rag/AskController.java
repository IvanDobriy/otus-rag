package ru.otus.rag;

import java.util.concurrent.Callable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AskController {
    private static final MediaType TEXT = MediaType.parseMediaType("text/plain;charset=UTF-8");
    private final AnswerService service;

    AskController(AnswerService service) {
        this.service = service;
    }

    @PostMapping(value = "/ask", consumes = MediaType.TEXT_PLAIN_VALUE, produces = MediaType.TEXT_PLAIN_VALUE)
    Callable<ResponseEntity<String>> ask(@RequestBody String question,
                                         @RequestParam(defaultValue = "") String mode) {
        return () -> {
            try {
                return ResponseEntity.ok().contentType(TEXT).body(service.answer(question, "grep".equals(mode)));
            } catch (RuntimeException error) {
                // Let the server record the underlying failure and return plain text to the caller.
                org.slf4j.LoggerFactory.getLogger(AskController.class).error("Request failed", error);
                return ResponseEntity.status(HttpStatus.BAD_GATEWAY).contentType(TEXT)
                        .body("Не удалось обработать вопрос");
            }
        };
    }
}
