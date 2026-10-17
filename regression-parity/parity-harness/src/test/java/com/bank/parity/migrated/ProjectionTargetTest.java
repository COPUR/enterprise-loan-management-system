package com.bank.parity.migrated;

import com.bank.parity.json.ExactJson;
import com.bank.parity.target.Exchange;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Section 1.5: the monolith side of a migrated read answers the projected row, 200 or 404. */
class ProjectionTargetTest {

    private final ProjectionTarget target = new ProjectionTarget("loanId", Map.of(
            "loan.get", Map.of("L-1", ExactJson.parse("{\"loanId\":\"L-1\",\"principalAmount\":6000.00}"))));

    @Test
    void answersTheProjectedBodyForAKeyItHoldsAnd404Otherwise() {
        Exchange hit = target.execute("loan.get", "banker", Map.of("loanId", "L-1"), null, Map.of());
        Exchange miss = target.execute("loan.get", "banker", Map.of("loanId", "L-2"), null, Map.of());

        assertThat(hit.status()).isEqualTo(200);
        assertThat(hit.body().get("principalAmount").toString()).isEqualTo("6000.00");
        assertThat(miss.status()).isEqualTo(404);
        assertThat(miss.body().get("key").asText()).isEqualTo("L-2");
        assertThat(target.name()).isEqualTo("legacy-rows");
    }

    @Test
    void anOperationWithoutAProjectionIsNotRunnable() {
        Exchange ex = target.execute("loan.schedule", "banker", Map.of("loanId", "L-1"), null, Map.of());

        assertThat(ex.runnable()).isFalse();
        assertThat(ex.notRunnableReason()).contains("loan.schedule");
    }
}
