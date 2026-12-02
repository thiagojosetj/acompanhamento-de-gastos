package br.com.acompanhamento.integration.pluggy;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import br.com.acompanhamento.ledger.CredentialVaultRepository;
import br.com.acompanhamento.ledger.LocalConsentRepository;
import br.com.acompanhamento.ledger.SyntheticBatchService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

class SyntheticFlowBoundaryTest {
    @Configuration(proxyBeanMethods = false)
    @Import({SyntheticLoopbackFlow.class, SyntheticBoundBatch.class})
    static class Config { }

    @Test
    void flowIsOnlyRegisteredInSyntheticProfileWithoutRemote() {
        var runner = new ApplicationContextRunner().withUserConfiguration(Config.class)
                .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
                .withBean(LocalConsentRepository.class, () -> mock(LocalConsentRepository.class))
                .withBean(CredentialVaultRepository.class, () -> mock(CredentialVaultRepository.class))
                .withBean(SyntheticBatchService.class, () -> mock(SyntheticBatchService.class));
        runner.run(context -> assertTrue(context.getBeansOfType(SyntheticLoopbackFlow.class).isEmpty()));
        runner.withPropertyValues("spring.profiles.active=remote,synthetic-integration")
                .run(context -> assertTrue(context.getBeansOfType(SyntheticLoopbackFlow.class).isEmpty()));
        runner.withPropertyValues("spring.profiles.active=synthetic-integration")
                .run(context -> assertEquals(1, context.getBeansOfType(SyntheticLoopbackFlow.class).size()));
    }
    @Test
    void directBatchCallRequiresPrincipalBeforeDatabaseAccess() {
        var jdbc = mock(JdbcTemplate.class);
        var consent = mock(LocalConsentRepository.class);
        var batches = mock(SyntheticBatchService.class);
        var bound = new SyntheticBoundBatch(jdbc, consent, batches);
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bound.store("owner-a", java.util.UUID.randomUUID(), 1,
                java.util.UUID.randomUUID(), 1, 1, java.util.List.of()));
        org.mockito.Mockito.verifyNoInteractions(jdbc, consent, batches);
    }

    @Test
    void bindingRequiresPrincipalBeforeDatabaseAccess() {
        var jdbc = mock(JdbcTemplate.class);
        var consent = mock(LocalConsentRepository.class);
        var vault = mock(CredentialVaultRepository.class);
        var batches = mock(SyntheticBoundBatch.class);
        var flow = new SyntheticLoopbackFlow(jdbc, consent, vault, batches);
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> flow.bind("owner-a", java.util.UUID.randomUUID(), 1,
                java.util.UUID.randomUUID()));
        org.mockito.Mockito.verifyNoInteractions(jdbc, consent, vault, batches);
    }
}
