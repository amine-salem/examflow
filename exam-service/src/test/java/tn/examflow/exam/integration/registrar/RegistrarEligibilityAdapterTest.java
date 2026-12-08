package tn.examflow.exam.integration.registrar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tn.examflow.exam.integration.registrar.generated.FaultCodeType;
import tn.examflow.exam.port.DependencyUnavailable;
import tn.examflow.exam.port.EligibilityDenied;
import tn.examflow.exam.port.EligibilityPort.Decision;
import tn.examflow.exam.port.EligibilityPort.Source;
import tn.examflow.exam.port.ErrorCode;

/**
 * Unit tests for the 5 cache-policy cases of {@link RegistrarEligibilityAdapter}
 * (plan section 8, decision 10).
 */
class RegistrarEligibilityAdapterTest {

    private static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");

    private final RegistrarClient registrarClient = mock(RegistrarClient.class);
    private final EligibilityCacheStore cacheStore = mock(EligibilityCacheStore.class);
    private final RegistrarProperties properties = new RegistrarProperties();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final RegistrarEligibilityAdapter adapter =
            new RegistrarEligibilityAdapter(registrarClient, cacheStore, properties, clock);

    @Test
    @DisplayName("1. Live positive answer updates snapshot and returns LIVE")
    void liveAllowedUpdatesCache() {
        Instant checkedAt = Instant.parse("2026-12-07T11:59:59Z");
        when(registrarClient.checkEligibility("S001", "SOA101")).thenReturn(checkedAt);

        Decision decision = adapter.check("S001", "SOA101");

        assertThat(decision.source()).isEqualTo(Source.LIVE);
        assertThat(decision.checkedAt()).isEqualTo(checkedAt);
        verify(cacheStore).saveAllowed("S001", "SOA101", checkedAt);
    }

    @Test
    @DisplayName("2. Live business fault updates snapshot and throws EligibilityDenied")
    void liveDeniedUpdatesCache() {
        when(registrarClient.checkEligibility("S002", "SOA101"))
                .thenThrow(new RegistrarBusinessFaultException(FaultCodeType.FEES_UNPAID, "Unpaid fees"));

        assertThatThrownBy(() -> adapter.check("S002", "SOA101"))
                .isInstanceOf(EligibilityDenied.class)
                .extracting(e -> ((EligibilityDenied) e).code())
                .isEqualTo(ErrorCode.FEES_UNPAID);

        verify(cacheStore).saveDenied("S002", "SOA101", ErrorCode.FEES_UNPAID, NOW);
    }

    @Test
    @DisplayName("3. Registrar unreachable + positive snapshot < 24h returns CACHE")
    void unreachableWithFreshPositiveCache() {
        Instant previousCheck = NOW.minus(Duration.ofHours(23));
        when(registrarClient.checkEligibility("S001", "SOA101"))
                .thenThrow(new RegistrarUnavailableException("timeout", null));
        when(cacheStore.find("S001", "SOA101"))
                .thenReturn(Optional.of(EligibilitySnapshot.allowed("S001", "SOA101", previousCheck)));

        Decision decision = adapter.check("S001", "SOA101");

        assertThat(decision.source()).isEqualTo(Source.CACHE);
        assertThat(decision.checkedAt()).isEqualTo(previousCheck);
    }

    @Test
    @DisplayName("4. Registrar unreachable + negative snapshot < 24h throws EligibilityDenied")
    void unreachableWithFreshNegativeCache() {
        Instant previousCheck = NOW.minus(Duration.ofHours(2));
        when(registrarClient.checkEligibility("S003", "SOA101"))
                .thenThrow(new RegistrarUnavailableException("connection refused", null));
        when(cacheStore.find("S003", "SOA101"))
                .thenReturn(Optional.of(EligibilitySnapshot.denied(
                        "S003", "SOA101", ErrorCode.STUDENT_NOT_ENROLLED, previousCheck)));

        assertThatThrownBy(() -> adapter.check("S003", "SOA101"))
                .isInstanceOf(EligibilityDenied.class)
                .extracting(e -> ((EligibilityDenied) e).code())
                .isEqualTo(ErrorCode.STUDENT_NOT_ENROLLED);
    }

    @Test
    @DisplayName("5a. Registrar unreachable + no snapshot throws DependencyUnavailable (503)")
    void unreachableWithNoCache() {
        when(registrarClient.checkEligibility("S001", "SOA101"))
                .thenThrow(new RegistrarUnavailableException("circuit open", null));
        when(cacheStore.find("S001", "SOA101")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> adapter.check("S001", "SOA101"))
                .isInstanceOf(DependencyUnavailable.class)
                .extracting(e -> ((DependencyUnavailable) e).code())
                .isEqualTo(ErrorCode.REGISTRAR_UNAVAILABLE);
    }

    @Test
    @DisplayName("5b. Registrar unreachable + snapshot >= 24h old throws DependencyUnavailable (503)")
    void unreachableWithExpiredCache() {
        Instant staleCheck = NOW.minus(Duration.ofHours(24));
        when(registrarClient.checkEligibility("S001", "SOA101"))
                .thenThrow(new RegistrarUnavailableException("timeout", null));
        when(cacheStore.find("S001", "SOA101"))
                .thenReturn(Optional.of(EligibilitySnapshot.allowed("S001", "SOA101", staleCheck)));

        assertThatThrownBy(() -> adapter.check("S001", "SOA101"))
                .isInstanceOf(DependencyUnavailable.class)
                .extracting(e -> ((DependencyUnavailable) e).code())
                .isEqualTo(ErrorCode.REGISTRAR_UNAVAILABLE);
    }
}
