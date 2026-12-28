package com.b2fy.backend.service;

import com.b2fy.backend.domain.*;
import com.b2fy.backend.dto.request.NovaPropostaRequest;
import com.b2fy.backend.exception.BusinessException;
import com.b2fy.backend.repository.LicitacaoRepository;
import com.b2fy.backend.repository.PropostaRepository;
import com.b2fy.backend.repository.UsuarioRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static com.b2fy.backend.service.Cenario.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PropostaServiceTest {

    private final PropostaRepository propostaRepository = mock(PropostaRepository.class);
    private final LicitacaoRepository licitacaoRepository = mock(LicitacaoRepository.class);
    private final UsuarioRepository usuarioRepository = mock(UsuarioRepository.class);
    private final EmailService emailService = mock(EmailService.class);

    private PropostaService service;
    private Usuario fornecedor;
    private Licitacao licitacao;

    @BeforeEach
    void setUp() {
        service = new PropostaService(propostaRepository, licitacaoRepository, usuarioRepository, emailService);
        ReflectionTestUtils.setField(service, "taxaPlataforma", new BigDecimal("0.10"));

        fornecedor = usuario(2L, TipoUsuario.FORNECEDOR);
        licitacao = licitacao(10L, usuario(1L, TipoUsuario.EMPRESA), FaseLicitacao.ABERTA, nicho("Limpeza", fornecedor));

        when(licitacaoRepository.findById(10L)).thenReturn(Optional.of(licitacao));
        when(usuarioRepository.findById(2L)).thenReturn(Optional.of(fornecedor));
        when(propostaRepository.saveAndFlush(any(Proposta.class))).thenAnswer(i -> i.getArgument(0));

        autenticarComo(fornecedor);
    }

    @AfterEach
    void limparAutenticacao() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("aplica a taxa de 10% e arredonda para centavos")
    void aplicaTaxa() {
        var resposta = service.enviar(10L, valor("99.99"), false);

        assertEquals(new BigDecimal("99.99"), resposta.valorOrcamento());
        assertEquals(new BigDecimal("109.99"), resposta.valorComTaxa());
        assertEquals(FaseProposta.FASE_1, resposta.fase());
        assertEquals(StatusProposta.ENVIADA, resposta.status());
    }

    @Test
    @DisplayName("recusa segunda proposta na mesma fase")
    void recusaPropostaRepetida() {
        when(propostaRepository.existsByLicitacaoIdAndFornecedorIdAndFase(10L, 2L, FaseProposta.FASE_1)).thenReturn(true);

        assertRecusada(false);
    }

    @Test
    @DisplayName("envio simultâneo: a restrição do banco vira erro de negócio e não sai e-mail")
    void recusaEnvioSimultaneo() {
        var violacao = new DataIntegrityViolationException("could not execute statement",
            new RuntimeException("duplicate key value violates unique constraint \"" + Proposta.UK_FORNECEDOR_FASE + "\""));
        when(propostaRepository.saveAndFlush(any(Proposta.class))).thenThrow(violacao);

        assertThrows(BusinessException.class, () -> service.enviar(10L, valor("100.00"), false));
        verifyNoMoreInteractions(emailService);
    }

    @Test
    @DisplayName("prazo: aceita no dia do fechamento e recusa no dia seguinte")
    void respeitaDataDeFechamento() {
        licitacao.setDataFechamento(LocalDate.now().minusDays(1));
        assertRecusada(false);

        licitacao.setDataFechamento(LocalDate.now());
        assertEquals(FaseProposta.FASE_1, service.enviar(10L, valor("100.00"), false).fase());
    }

    @Test
    @DisplayName("prazo: a segunda fase pode acontecer depois do fechamento")
    void segundaFaseDepoisDoFechamento() {
        licitacao.setFase(FaseLicitacao.SEGUNDA_FASE);
        licitacao.setDataFechamento(LocalDate.now().minusDays(1));
        primeiraFaseCom(StatusProposta.SELECIONADA_2FASE);

        assertEquals(FaseProposta.FASE_2, service.enviar(10L, valor("100.00"), true).fase());
    }

    @Test
    @DisplayName("recusa fornecedor fora do nicho")
    void recusaForaDoNicho() {
        autenticarComo(usuario(50L, TipoUsuario.FORNECEDOR));

        assertRecusada(false);
    }

    @Test
    @DisplayName("recusa proposta em licitação encerrada")
    void recusaEncerrada() {
        licitacao.setFase(FaseLicitacao.ENCERRADA);

        assertRecusada(false);
        assertRecusada(true);
    }

    @Test
    @DisplayName("recusa proposta de uma fase diferente da atual")
    void recusaFaseDiferente() {
        assertRecusada(true);

        licitacao.setFase(FaseLicitacao.SEGUNDA_FASE);
        assertRecusada(false);
    }

    @Test
    @DisplayName("segunda fase: aceita quem foi selecionado")
    void segundaFaseAceitaSelecionado() {
        licitacao.setFase(FaseLicitacao.SEGUNDA_FASE);
        primeiraFaseCom(StatusProposta.SELECIONADA_2FASE);

        var resposta = service.enviar(10L, valor("80.00"), true);

        assertEquals(FaseProposta.FASE_2, resposta.fase());
        assertEquals(new BigDecimal("88.00"), resposta.valorComTaxa());
    }

    @Test
    @DisplayName("segunda fase: recusa quem não foi selecionado")
    void segundaFaseRecusaNaoSelecionado() {
        licitacao.setFase(FaseLicitacao.SEGUNDA_FASE);
        primeiraFaseCom(StatusProposta.ENVIADA);

        assertRecusada(true);
    }

    private void primeiraFaseCom(StatusProposta status) {
        Proposta anterior = proposta(100L, licitacao, fornecedor, FaseProposta.FASE_1);
        anterior.setStatus(status);
        when(propostaRepository.findByLicitacaoIdAndFase(10L, FaseProposta.FASE_1)).thenReturn(List.of(anterior));
    }

    private void assertRecusada(boolean segundaFase) {
        assertThrows(BusinessException.class, () -> service.enviar(10L, valor("100.00"), segundaFase));
        verify(propostaRepository, never()).saveAndFlush(any());
    }

    private static NovaPropostaRequest valor(String valor) {
        return new NovaPropostaRequest("Proposta", new BigDecimal(valor));
    }
}
