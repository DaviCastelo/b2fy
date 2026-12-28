package com.b2fy.backend.service;

import com.b2fy.backend.domain.*;
import com.b2fy.backend.dto.request.AtualizarLicitacaoRequest;
import com.b2fy.backend.dto.request.NovaLicitacaoRequest;
import com.b2fy.backend.exception.BusinessException;
import com.b2fy.backend.repository.LicitacaoRepository;
import com.b2fy.backend.repository.NichoRepository;
import com.b2fy.backend.repository.PropostaRepository;
import com.b2fy.backend.repository.UsuarioRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static com.b2fy.backend.service.Cenario.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class LicitacaoServiceTest {

    private final LicitacaoRepository licitacaoRepository = mock(LicitacaoRepository.class);
    private final UsuarioRepository usuarioRepository = mock(UsuarioRepository.class);
    private final PropostaRepository propostaRepository = mock(PropostaRepository.class);
    private final NichoRepository nichoRepository = mock(NichoRepository.class);
    private final EmailService emailService = mock(EmailService.class);
    private final NotificacaoService notificacaoService = mock(NotificacaoService.class);

    private LicitacaoService service;
    private Usuario empresa;
    private Usuario fornecedor;
    private Usuario outroFornecedor;
    private Nicho nicho;
    private Licitacao licitacao;

    @BeforeEach
    void setUp() {
        service = new LicitacaoService(licitacaoRepository, usuarioRepository, propostaRepository,
            nichoRepository, emailService, notificacaoService);
        ReflectionTestUtils.setField(service, "diasMinimosFechamento", 3);

        empresa = usuario(1L, TipoUsuario.EMPRESA);
        fornecedor = usuario(2L, TipoUsuario.FORNECEDOR);
        outroFornecedor = usuario(3L, TipoUsuario.FORNECEDOR);
        nicho = nicho("Limpeza", fornecedor, outroFornecedor);
        licitacao = licitacao(10L, empresa, FaseLicitacao.ABERTA, nicho);

        when(usuarioRepository.findById(1L)).thenReturn(Optional.of(empresa));
        when(licitacaoRepository.findById(10L)).thenReturn(Optional.of(licitacao));
        when(licitacaoRepository.save(any(Licitacao.class))).thenAnswer(i -> i.getArgument(0));
        when(nichoRepository.findByNomeIgnoreCase("Limpeza")).thenReturn(Optional.of(nicho));

        autenticarComo(empresa);
    }

    @AfterEach
    void limparAutenticacao() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("criar: abre a licitação e avisa os fornecedores do nicho")
    void criarAbreENotifica() {
        when(usuarioRepository.findFornecedoresByNichoNomes(TipoUsuario.FORNECEDOR, List.of("Limpeza")))
            .thenReturn(List.of(fornecedor, outroFornecedor));

        var resposta = service.criar(novaLicitacao(LocalDate.now().plusDays(5)));

        assertEquals(FaseLicitacao.ABERTA, resposta.fase());
        verify(notificacaoService).criarLicitacaoAberta(eq(fornecedor), any(Licitacao.class), anyString());
        verify(notificacaoService).criarLicitacaoAberta(eq(outroFornecedor), any(Licitacao.class), anyString());
    }

    @Test
    @DisplayName("criar: recusa fechamento antes do prazo mínimo")
    void criarRecusaPrazoCurto() {
        assertThrows(BusinessException.class, () -> service.criar(novaLicitacao(LocalDate.now().plusDays(1))));
        verify(licitacaoRepository, never()).save(any());
    }

    @Test
    @DisplayName("criar: fornecedor não pode abrir licitação")
    void criarRecusaFornecedor() {
        autenticarComo(fornecedor);
        when(usuarioRepository.findById(2L)).thenReturn(Optional.of(fornecedor));

        assertThrows(BusinessException.class, () -> service.criar(novaLicitacao(LocalDate.now().plusDays(5))));
        verify(licitacaoRepository, never()).save(any());
    }

    @Test
    @DisplayName("atualizar: só vale na fase aberta")
    void atualizarSoNaFaseAberta() {
        licitacao.setFase(FaseLicitacao.SEGUNDA_FASE);
        var request = new AtualizarLicitacaoRequest("Novo nome", null, LocalDate.now().plusDays(5), List.of("Limpeza"));

        assertThrows(BusinessException.class, () -> service.atualizar(10L, request));
        verify(licitacaoRepository, never()).save(any());
    }

    @Test
    @DisplayName("segunda fase: avança e marca só as propostas selecionadas")
    void segundaFaseMarcaSelecionadas() {
        Proposta selecionada = registrar(proposta(100L, licitacao, fornecedor, FaseProposta.FASE_1));
        Proposta naoSelecionada = registrar(proposta(101L, licitacao, outroFornecedor, FaseProposta.FASE_1));

        service.irParaSegundaFase(10L, List.of(100L));

        assertEquals(FaseLicitacao.SEGUNDA_FASE, licitacao.getFase());
        assertEquals(StatusProposta.SELECIONADA_2FASE, selecionada.getStatus());
        assertEquals(StatusProposta.ENVIADA, naoSelecionada.getStatus());
        verify(notificacaoService).criarSelecionado2Fase(eq(fornecedor), eq(licitacao), anyString());
        verify(notificacaoService, never()).criarSelecionado2Fase(eq(outroFornecedor), any(), anyString());
    }

    @Test
    @DisplayName("segunda fase: não avança duas vezes nem depois de encerrada")
    void segundaFaseSoAPartirDaAberta() {
        registrar(proposta(100L, licitacao, fornecedor, FaseProposta.FASE_1));
        for (FaseLicitacao fase : List.of(FaseLicitacao.SEGUNDA_FASE, FaseLicitacao.ENCERRADA)) {
            licitacao.setFase(fase);
            assertThrows(BusinessException.class, () -> service.irParaSegundaFase(10L, List.of(100L)));
            assertEquals(fase, licitacao.getFase());
        }
    }

    @Test
    @DisplayName("segunda fase: não avança sem nenhuma proposta válida")
    void segundaFaseExigePropostaValida() {
        Licitacao outra = licitacao(11L, empresa, FaseLicitacao.ABERTA, nicho);
        registrar(proposta(300L, outra, fornecedor, FaseProposta.FASE_1));

        for (List<Long> ids : List.of(List.<Long>of(), List.of(300L))) {
            assertThrows(BusinessException.class, () -> service.irParaSegundaFase(10L, ids));
            assertEquals(FaseLicitacao.ABERTA, licitacao.getFase());
        }
    }

    @Test
    @DisplayName("segunda fase: outra empresa não pode avançar")
    void segundaFaseRecusaOutraEmpresa() {
        registrar(proposta(100L, licitacao, fornecedor, FaseProposta.FASE_1));
        autenticarComo(usuario(99L, TipoUsuario.EMPRESA));

        assertThrows(BusinessException.class, () -> service.irParaSegundaFase(10L, List.of(100L)));
        assertEquals(FaseLicitacao.ABERTA, licitacao.getFase());
    }

    @Test
    @DisplayName("ganhador: encerra a partir da primeira fase")
    void ganhadorNaPrimeiraFase() {
        Proposta vencedora = registrar(proposta(100L, licitacao, fornecedor, FaseProposta.FASE_1));

        service.definirGanhador(10L, 100L);

        assertEquals(FaseLicitacao.ENCERRADA, licitacao.getFase());
        assertEquals(fornecedor, licitacao.getGanhador());
        assertNotNull(licitacao.getEncerradaEm());
        assertEquals(StatusProposta.GANHADORA, vencedora.getStatus());
        verify(notificacaoService).criarGanhador(eq(fornecedor), eq(licitacao), anyString());
    }

    @Test
    @DisplayName("ganhador: encerra a partir da segunda fase")
    void ganhadorNaSegundaFase() {
        licitacao.setFase(FaseLicitacao.SEGUNDA_FASE);
        registrar(proposta(200L, licitacao, fornecedor, FaseProposta.FASE_2));

        service.definirGanhador(10L, 200L);

        assertEquals(FaseLicitacao.ENCERRADA, licitacao.getFase());
        assertEquals(fornecedor, licitacao.getGanhador());
    }

    @Test
    @DisplayName("ganhador: proposta da primeira fase não vence na segunda")
    void ganhadorRecusaPropostaDeOutraFase() {
        licitacao.setFase(FaseLicitacao.SEGUNDA_FASE);
        registrar(proposta(100L, licitacao, fornecedor, FaseProposta.FASE_1));

        assertThrows(BusinessException.class, () -> service.definirGanhador(10L, 100L));
        assertEquals(FaseLicitacao.SEGUNDA_FASE, licitacao.getFase());
        assertNull(licitacao.getGanhador());
    }

    @Test
    @DisplayName("ganhador: recusa proposta de outra licitação")
    void ganhadorRecusaPropostaDeOutraLicitacao() {
        Licitacao outra = licitacao(11L, empresa, FaseLicitacao.ABERTA, nicho);
        registrar(proposta(300L, outra, fornecedor, FaseProposta.FASE_1));

        assertThrows(BusinessException.class, () -> service.definirGanhador(10L, 300L));
        assertEquals(FaseLicitacao.ABERTA, licitacao.getFase());
    }

    @Test
    @DisplayName("ganhador: não troca depois de encerrada")
    void ganhadorNaoTrocaDepoisDeEncerrada() {
        registrar(proposta(100L, licitacao, fornecedor, FaseProposta.FASE_1));
        registrar(proposta(101L, licitacao, outroFornecedor, FaseProposta.FASE_1));
        service.definirGanhador(10L, 100L);

        assertThrows(BusinessException.class, () -> service.definirGanhador(10L, 101L));
        assertEquals(fornecedor, licitacao.getGanhador());
    }

    @Test
    @DisplayName("ganhador: outra empresa não pode escolher")
    void ganhadorRecusaOutraEmpresa() {
        registrar(proposta(100L, licitacao, fornecedor, FaseProposta.FASE_1));
        autenticarComo(usuario(99L, TipoUsuario.EMPRESA));

        assertThrows(BusinessException.class, () -> service.definirGanhador(10L, 100L));
        assertEquals(FaseLicitacao.ABERTA, licitacao.getFase());
    }

    private Proposta registrar(Proposta proposta) {
        when(propostaRepository.findById(proposta.getId())).thenReturn(Optional.of(proposta));
        return proposta;
    }

    private static NovaLicitacaoRequest novaLicitacao(LocalDate fechamento) {
        return new NovaLicitacaoRequest("Limpeza predial", "Escritório de 3 andares", fechamento, List.of("Limpeza"));
    }
}
