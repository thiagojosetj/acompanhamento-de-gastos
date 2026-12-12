package br.com.acompanhamento.integration.pluggy;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import br.com.acompanhamento.ledger.CredentialVaultRepository;
import br.com.acompanhamento.ledger.LocalConsentRepository;
import br.com.acompanhamento.ledger.IdempotentCaptureRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

class SyntheticFlowBoundaryTest {
    @Configuration(proxyBeanMethods = false)
    @Import({SyntheticLoopbackFlow.class, SyntheticBindings.class, SyntheticBoundBatch.class, SyntheticPersonalEvidence.class})
    static class Config { }

    @Test
    void flowIsOnlyRegisteredInSyntheticProfileWithoutRemote() {
        var runner = new ApplicationContextRunner().withUserConfiguration(Config.class)
                .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
                .withBean(LocalConsentRepository.class, () -> mock(LocalConsentRepository.class))
                .withBean(CredentialVaultRepository.class, () -> mock(CredentialVaultRepository.class))
                .withBean(IdempotentCaptureRepository.class, () -> mock(IdempotentCaptureRepository.class));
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
        var captures = mock(IdempotentCaptureRepository.class);
        var bound = new SyntheticBoundBatch(jdbc, consent, captures, mock(SyntheticPersonalEvidence.class));
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bound.store("owner-a", java.util.UUID.randomUUID(), 1,
                new SyntheticBindings.Binding(java.util.UUID.randomUUID(), 1), 1, 1, java.util.List.of()));
        org.mockito.Mockito.verifyNoInteractions(jdbc, consent, captures);
    }

    @Test
    void bothReadersRequireThePrincipalBeforeLookingUpCredentialsOrBindings() {
        var jdbc = mock(JdbcTemplate.class);
        var consent = mock(LocalConsentRepository.class);
        var vault = mock(CredentialVaultRepository.class);
        var batches = mock(SyntheticBoundBatch.class);
        var bindings = mock(SyntheticBindings.class);
        var evidence = mock(SyntheticPersonalEvidence.class);
        var sandbox = new SyntheticLoopbackFlow(jdbc, consent, vault, batches, bindings);
        var personal = new SyntheticPersonalFlow(jdbc, vault, evidence, batches);
        var endpoint = java.net.URI.create("http://127.0.0.1:8080");
        var source = java.util.UUID.randomUUID();
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () ->
                sandbox.read("owner-a", source, 1, 1, null, endpoint, "synthetic-id"));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () ->
                personal.read("owner-a", source, 1, 1, null, endpoint));
        org.mockito.Mockito.verifyNoInteractions(jdbc, consent, vault, batches, bindings, evidence);
    }

    @Test
    void bothReadersClearTheVaultBufferWhenConfigurationIsRejectedBeforeSending() {
        var jdbc = mock(JdbcTemplate.class);
        var vault = mock(CredentialVaultRepository.class);
        var batches = mock(SyntheticBoundBatch.class);
        var bindings = mock(SyntheticBindings.class);
        var evidence = mock(SyntheticPersonalEvidence.class);
        var sandbox = new SyntheticLoopbackFlow(jdbc, mock(LocalConsentRepository.class), vault, batches, bindings);
        var personal = new SyntheticPersonalFlow(jdbc, vault, evidence, batches);
        var endpoint = java.net.URI.create("http://127.0.0.1:8080");
        var source = java.util.UUID.randomUUID();
        var binding = new SyntheticBindings.Binding(java.util.UUID.randomUUID(), 1);
        var key = new javax.crypto.spec.SecretKeySpec(new byte[32], "AES");
        byte[] sandboxBuffer = {5, 7, 8}, personalBuffer = {4, 3, 2};
        org.mockito.Mockito.when(bindings.readable("owner-a", source)).thenReturn(binding);
        org.mockito.Mockito.when(evidence.current("owner-a", source))
                .thenReturn(new SyntheticPersonalEvidence.Revisions(binding, 1, 1));
        org.mockito.Mockito.when(jdbc.query(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.<org.springframework.jdbc.core.RowMapper<Long>>any(),
                org.mockito.ArgumentMatchers.eq("owner-a"), org.mockito.ArgumentMatchers.eq(source),
                org.mockito.ArgumentMatchers.eq(1))).thenReturn(java.util.List.of(1L));
        org.mockito.Mockito.when(vault.load("owner-a", source, 1, 1, key))
                .thenReturn(java.util.Optional.of(sandboxBuffer)).thenReturn(java.util.Optional.of(personalBuffer));
        var context = org.springframework.security.core.context.SecurityContextHolder.getContext();
        context.setAuthentication(org.springframework.security.authentication.UsernamePasswordAuthenticationToken
                .authenticated("owner-a", null, java.util.List.of()));
        try {
            assertThrows(PluggySandboxClient.PluggyException.class, () ->
                    sandbox.read("owner-a", source, 1, 1, key, endpoint, ""));
            assertArrayEquals(new byte[3], sandboxBuffer);
            assertThrows(SyntheticLoopbackFlow.FlowException.class, () ->
                    personal.read("owner-a", source, 1, 1, key, endpoint));
            assertArrayEquals(new byte[3], personalBuffer);
            org.mockito.Mockito.verifyNoInteractions(batches);
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    void decisionsAndPersonalWritesAuthorizeBeforeLookingUpOrLockingAnything() {
        var jdbc = mock(JdbcTemplate.class);
        var consent = mock(LocalConsentRepository.class);
        var captures = mock(IdempotentCaptureRepository.class);
        var bindings = new SyntheticBindings(jdbc, consent);
        var evidence = new SyntheticPersonalEvidence(jdbc, consent);
        var batch = new SyntheticBoundBatch(jdbc, consent, captures, evidence);
        var source = java.util.UUID.randomUUID();
        var binding = new SyntheticBindings.Binding(java.util.UUID.randomUUID(), 1);
        var revisions = new SyntheticPersonalEvidence.Revisions(binding, 1, 1);
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () ->
                bindings.change("owner-a", source, 1, binding, java.util.UUID.randomUUID()));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bindings.review("owner-a", source, 1, binding));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> evidence.requireCurrent("owner-a", source, 1, revisions));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () ->
                batch.storePersonal("owner-a", source, 1, binding, 1, 1, revisions, java.time.Instant.now().plusSeconds(60), java.util.List.of()));
        org.mockito.Mockito.verifyNoInteractions(jdbc, consent, captures);
        assertEquals("Revisions[redacted]", revisions.toString());
    }

    @Test
    void bindingRequiresPrincipalBeforeDatabaseAccess() {
        var jdbc = mock(JdbcTemplate.class);
        var consent = mock(LocalConsentRepository.class);
        var vault = mock(CredentialVaultRepository.class);
        var batches = mock(SyntheticBoundBatch.class);
        var flow = new SyntheticLoopbackFlow(jdbc, consent, vault, batches, mock(SyntheticBindings.class));
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> flow.bind("owner-a", java.util.UUID.randomUUID(), 1,
                java.util.UUID.randomUUID()));
        org.mockito.Mockito.verifyNoInteractions(jdbc, consent, vault, batches);
    }
}
