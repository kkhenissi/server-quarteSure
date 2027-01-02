package com.fdc.quartesure.quartesurebackend.individual;

import com.fdc.quartesure.quartesurebackend.JWT.*;
import com.fdc.quartesure.quartesurebackend.dao.UserDao;
import com.fdc.quartesure.quartesurebackend.handler.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.core.userdetails.User;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static com.fdc.quartesure.quartesurebackend.individual.IndividualPalmaresService.Course;
import static com.fdc.quartesure.quartesurebackend.individual.IndividualPalmaresService.Partant;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitWebConfig(IndividualPalmaresControllerTest.Config.class)
class IndividualPalmaresControllerTest {
    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, JwtFilter.class, IndividualPalmaresController.class, GlobalExceptionHandler.class})
    static class Config {
        @Bean UserDao userDao() { return mock(UserDao.class); }
        @Bean JwtUtil tokens() { return mock(JwtUtil.class); }
        @Bean CustomerUsersDetailsService users() { return mock(CustomerUsersDetailsService.class); }
        @Bean IndividualPalmaresService service() {
            return spy(new IndividualPalmaresService(mock(NamedParameterJdbcTemplate.class)));
        }
    }

    private static final String PATH = "/api/individual/palmares";
    private static final String BODY = """
            {"courseKey":"R1C2","raceDate":"2025-06-15","discipline":"ATTELE",
             "distance":2000,"hippodrome":"V","terrain":null,"startingMode":"VOLTE",
             "participants":[{"numPmu":7,"chevalId":"001","poids":60,"corde":4,"recul":0},
                             {"numPmu":2,"chevalId":null},{"numPmu":3,"chevalId":"1"}]}
            """;

    @Autowired IndividualPalmaresService service;
    private MockMvc mvc;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context, @Autowired JwtUtil tokens,
               @Autowired CustomerUsersDetailsService users) {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var user = User.withUsername("reader").password("unused").roles("user").build();
        when(tokens.extractUserName("valid")).thenReturn("reader");
        when(users.loadUserByUsername("reader")).thenReturn(user);
        when(tokens.validateToken("valid", user)).thenReturn(true);
        clearInvocations(service);
    }

    private ResultActions send(String body) throws Exception {
        return mvc.perform(post(PATH).contentType("application/json").content(body)
                .header("Authorization", "Bearer valid"));
    }

    @Test
    void authenticatedBatchWithoutHistory() throws Exception {
        String first = "$.participants[0].configurations[0]";
        send(BODY).andExpect(status().isOk())
                .andExpect(jsonPath("$.courseKey").value("R1C2"))
                .andExpect(jsonPath("$.participants.length()").value(3))
                .andExpect(jsonPath("$.participants[0].numPmu").value(7))
                .andExpect(jsonPath("$.participants[0].chevalId").value("001"))
                .andExpect(jsonPath("$.participants[0].configurations.length()").value(8))
                .andExpect(jsonPath(first + ".configuration").value("GLOBAL"))
                .andExpect(jsonPath(first + ".historique.disputees").value(0))
                .andExpect(jsonPath(first + ".historique.fiabilite").value(nullValue()))
                .andExpect(jsonPath(first + ".douzeMois.competitivite").value(nullValue()))
                .andExpect(jsonPath("$.participants[1].chevalId").value(nullValue()))
                .andExpect(jsonPath("$.participants[1].configurations").value(nullValue()))
                .andExpect(jsonPath("$.participants[2].chevalId").value("1"));
        verify(service).calculer(new Course(LocalDate.of(2025,6,15), "ATTELE", 2000, "V", null, "VOLTE"),
                List.of(new Partant(7, "001", new BigDecimal("60"), 4, 0),
                        new Partant(3, "1", null, null, null)));
        verify(service, times(1)).calculer(any(), any(), any());
    }

    @Test
    void optionalContext() throws Exception {
        send("""
                {"courseKey":"R1C2","raceDate":"2025-06-15","discipline":"PLAT",
                 "participants":[{"numPmu":1,"chevalId":"A"}]}
                """).andExpect(status().isOk())
                .andExpect(jsonPath("$.participants[0].configurations[1].configuration").value("DISTANCE"))
                .andExpect(jsonPath("$.participants[0].configurations[1].historique").value(nullValue()))
                .andExpect(jsonPath("$.participants[0].configurations[1].douzeMois").value(nullValue()));
    }

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(post(PATH).contentType("application/json").content(BODY)).andExpect(status().isForbidden());
        mvc.perform(post(PATH).header("Authorization", "Bearer invalid").contentType("application/json")
                .content(BODY)).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{", "[]", "[null]", "[{}]", "[{\"numPmu\":0}]",
            "[{\"numPmu\":1},{\"numPmu\":1}]",
            "[{\"numPmu\":1,\"chevalId\":\"A\"},{\"numPmu\":2,\"chevalId\":\"A\"}]",
            "[{\"numPmu\":1,\"recul\":-1}]"})
    void invalidParticipants(String participants) throws Exception {
        send(BODY.substring(0, BODY.indexOf('[')) + participants + "}").andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void invalidRace() throws Exception {
        for (String value : List.of("R1C2", "2025-06-15", "ATTELE"))
            send(BODY.replace(value, "")).andExpect(status().isBadRequest());
        send(BODY.replace("2000", "-1")).andExpect(status().isBadRequest());
        send(BODY.replace("ATTELE", "INVALID")).andExpect(status().isBadRequest());
    }
}
