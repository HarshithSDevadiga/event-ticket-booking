package com.example.eventticket.service;

import com.example.eventticket.dto.HealthResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HealthServiceTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @InjectMocks
    private HealthService healthService;

    @Test
    void checkReportsUpWhenDatabaseAnswers() {
        when(jdbcTemplate.queryForObject("SELECT 1", Integer.class)).thenReturn(1);

        HealthResponse response = healthService.check();

        assertThat(response).isEqualTo(new HealthResponse("UP", "UP"));
        verify(jdbcTemplate).queryForObject("SELECT 1", Integer.class);
    }

    @Test
    void checkFailsWhenDatabaseReturnsUnexpectedValue() {
        when(jdbcTemplate.queryForObject("SELECT 1", Integer.class)).thenReturn(0);

        assertThatThrownBy(() -> healthService.check())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Database health check failed");
    }

    @Test
    void checkFailsWhenDatabaseReturnsNoValue() {
        when(jdbcTemplate.queryForObject("SELECT 1", Integer.class)).thenReturn(null);

        assertThatThrownBy(() -> healthService.check())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Database health check failed");
    }
}
