package ru.otus.rag;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AskControllerTest {
    @Test
    void acceptsAndReturnsUtf8PlainText() throws Exception {
        var service = mock(AnswerService.class);
        when(service.answer("Что измеряют?", true)).thenReturn("Толщину");
        var mvc = MockMvcBuilders.standaloneSetup(new AskController(service)).build();
        var result = mvc.perform(post("/ask?mode=grep")
                        .contentType("text/plain;charset=UTF-8").content("Что измеряют?"))
                .andExpect(request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(result)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                .andExpect(content().string("Толщину"));
        mvc.perform(post("/ask").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnsupportedMediaType());
    }
}
