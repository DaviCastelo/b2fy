package com.b2fy.backend.service;

import com.b2fy.backend.domain.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

/** Dados de apoio para os testes das regras de licitação. */
final class Cenario {

    private Cenario() {}

    static Usuario usuario(Long id, TipoUsuario tipo) {
        Usuario u = new Usuario();
        u.setId(id);
        u.setTipo(tipo);
        u.setNome("Usuário " + id);
        u.setEmail("usuario" + id + "@example.com");
        return u;
    }

    static Nicho nicho(String nome, Usuario... usuarios) {
        Nicho n = new Nicho();
        n.setNome(nome);
        n.setUsuarios(Set.of(usuarios));
        return n;
    }

    static Licitacao licitacao(Long id, Usuario empresa, FaseLicitacao fase, Nicho nicho) {
        Licitacao l = new Licitacao();
        l.setId(id);
        l.setEmpresa(empresa);
        l.setNome("Licitação " + id);
        l.setDataFechamento(LocalDate.now().plusDays(10));
        l.setFase(fase);
        l.setNichos(Set.of(nicho));
        return l;
    }

    static Proposta proposta(Long id, Licitacao licitacao, Usuario fornecedor, FaseProposta fase) {
        Proposta p = new Proposta();
        p.setId(id);
        p.setLicitacao(licitacao);
        p.setFornecedor(fornecedor);
        p.setFase(fase);
        p.setValorOrcamento(new BigDecimal("100.00"));
        p.setValorComTaxa(new BigDecimal("110.00"));
        return p;
    }

    static void autenticarComo(Usuario usuario) {
        SecurityContextHolder.getContext()
            .setAuthentication(new UsernamePasswordAuthenticationToken(usuario.getId(), null));
    }
}
