package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

class SyntheticBatchBoundaryTest {
    @Configuration(proxyBeanMethods = false)
    @Import(SyntheticBatchService.class)
    static class Config { }

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner().withUserConfiguration(Config.class)
                .withBean(LocalConsentRepository.class, () -> mock(LocalConsentRepository.class))
                .withBean(IdempotentCaptureRepository.class, () -> mock(IdempotentCaptureRepository.class));
    }

    @AfterEach
    void clearContext() { SecurityContextHolder.clearContext(); }

    @Test
    void beanIsEnabledOnlyWithSyntheticAndWithoutRemote() {
        runner().run(context -> assertFalse(!context.getBeansOfType(SyntheticBatchService.class).isEmpty()));
        runner().withPropertyValues("spring.profiles.active=remote").run(context -> assertFalse(!context.getBeansOfType(SyntheticBatchService.class).isEmpty()));
        runner().withPropertyValues("spring.profiles.active=remote,synthetic-integration").run(context -> assertFalse(!context.getBeansOfType(SyntheticBatchService.class).isEmpty()));
        runner().withPropertyValues("spring.profiles.active=synthetic-integration").run(context -> assertTrue(!context.getBeansOfType(SyntheticBatchService.class).isEmpty()));
    }

    @Test
    void acceptsTheDocumentedMaximumBatchSize() {
        var consent = mock(LocalConsentRepository.class);
        var captures = mock(IdempotentCaptureRepository.class);
        when(consent.lockForUnboundBatch(anyString(), any(), anyLong())).thenReturn(true);
        when(captures.save(anyString(), any(), anyLong(), any(), any())).thenReturn(
                new IdempotentCaptureRepository.Result(IdempotentCaptureRepository.Outcome.CREATED, UUID.randomUUID(), null));
        var service = new SyntheticBatchService(consent, captures);
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated("owner-a", null, List.of()));
        var data = new IdempotentCaptureRepository.Data("synthetic-account", "synthetic-record", null, null, null, IdempotentCaptureRepository.State.UNKNOWN);
        var result = service.ingest("owner-a", UUID.randomUUID(), 1, java.util.Collections.nCopies(1000, data));
        assertEquals(SyntheticBatchService.Status.STORED_UNVERIFIED, result.status());
        assertEquals(1000, result.created());
    }

    @Test
    void deniesMissingAnonymousUnauthenticatedAndDifferentPrincipalBeforeProcessing() {
        var consent = mock(LocalConsentRepository.class);
        var captures = mock(IdempotentCaptureRepository.class);
        when(consent.lockForUnboundBatch(anyString(), any(), anyLong())).thenReturn(true);
        var service = new SyntheticBatchService(consent, captures);
        UUID source = UUID.randomUUID();
        assertThrows(SyntheticBatchService.BatchException.class, () -> service.ingest("owner-a", source, 1, List.of()));
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("synthetic-key", "owner-a", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        assertThrows(SyntheticBatchService.BatchException.class, () -> service.ingest("owner-a", source, 1, List.of()));
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.unauthenticated("owner-a", null));
        assertThrows(SyntheticBatchService.BatchException.class, () -> service.ingest("owner-a", source, 1, List.of()));
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated("owner-b", null, List.of()));
        assertThrows(SyntheticBatchService.BatchException.class, () -> service.ingest("owner-a", source, 1, List.of()));
        verifyNoInteractions(consent, captures);
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated("owner-a", null, List.of()));
        assertEquals(SyntheticBatchService.Status.EMPTY_UNCONFIRMED, service.ingest("owner-a", source, 1, List.of()).status());
    }
}
