package com.carlesso.pilatesapi.controller;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.enums.DesfechoAusencia;
import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.StatusConfirmacao;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoContrato;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import com.carlesso.pilatesapi.support.PostgresTestcontainerSupport;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** {@code statusPagamento} nas respostas de aula (#286): o valor em cada rota e quem pode vê-lo. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class StatusPagamentoAulaIntegrationTest extends PostgresTestcontainerSupport {

    private static final LocalDate DIA = LocalDate.of(2026, 3, 2);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private EntityManager em;

    private Paciente paciente;
    private Plano plano;
    private Profissional profissional;

    @BeforeEach
    void setUp() {
        paciente = new Paciente();
        paciente.setNome("Gabi");
        paciente.setEmail("gabi@statuspagamento.com");
        paciente.setCpf("60000000099");
        paciente.setTelefone("(45) 99999-0001");
        em.persist(paciente);
        plano = new Plano();
        plano.setPaciente(paciente);
        plano.setTipo(TipoPagamento.MENSAL);
        plano.setValor(new BigDecimal("400.00"));
        plano.setFrequenciaSemanal(FrequenciaSemanal.UMA_VEZ);
        plano.setDataInicio(DIA);
        plano.setDiasSemana(List.of(DayOfWeek.MONDAY));
        em.persist(plano);
        profissional = new Profissional();
        profissional.setNome("Camila");
        profissional.setEmail("camila@statuspagamento.com");
        profissional.setCpf("60000000088");
        profissional.setTipoContrato(TipoContrato.AUTONOMO);
        profissional.setPercentualPagamentoAula(new BigDecimal("45.00"));
        profissional.setDataInicio(DIA);
        em.persist(profissional);
    }

    @ParameterizedTest
    @EnumSource(StatusPagamento.class)
    void consultas_trazemOStatusDoPagamento(StatusPagamento esperado) throws Exception {
        Aula aula = aula(esperado);
        aula.registrarConfirmacao(
                StatusConfirmacao.NAO_VEM, DesfechoAusencia.REPOSICAO, null, "a@b.com", DIA.atStartOfDay());
        limpar();

        consultar(agenda(), "ADMIN").andExpect(jsonPath("$[0].statusPagamento").value(esperado.name()));
        consultar(get("/aulas/paciente/" + paciente.getId()), "ADMIN")
                .andExpect(jsonPath("$.content[0].statusPagamento").value(esperado.name()));
        consultar(get("/aulas/pagamento/" + aula.getPagamento().getId()), "ADMIN")
                .andExpect(jsonPath("$[0].statusPagamento").value(esperado.name()));
        consultar(get("/aulas/reposicoes-pendentes").param("pacienteId", "" + paciente.getId()), "ADMIN")
                .andExpect(jsonPath("$[0].statusPagamento").value(esperado.name()));
        consultar(get("/aulas/" + aula.getId()), "ADMIN")
                .andExpect(jsonPath("$.statusPagamento").value(esperado.name()));
    }

    @Test
    void alteracoes_trazemOStatusDoPagamento() throws Exception {
        Aula aula = aula(StatusPagamento.VENCIDO);
        limpar();
        String rota = "/aulas/" + aula.getId();

        alterar(rota + "/confirmacao", "{\"status\":\"CONFIRMADA\"}");
        alterar(rota + "/detalhes", "{\"modalidade\":\"ONLINE\"}");
        alterar(rota + "/remarcar", "{\"data\":\"2026-03-03\"}");
        alterar(rota + "/profissional", "{\"profissionalId\":" + profissional.getId() + "}");
        alterar(rota + "/realizar", "{}");
    }

    @Test
    void atendimento_aninhaOStatusSoParaQuemAcessaCobrancas() throws Exception {
        Aula aula = aula(StatusPagamento.PENDENTE);
        aula.setProfissional(profissional);
        limpar();
        String rota = "/aulas/" + aula.getId() + "/atendimento";

        consultar(post(rota), "ADMIN")
                .andExpect(jsonPath("$.aula.statusPagamento").value("PENDENTE"));
        consultar(get(rota), "PROFISSIONAL")
                .andExpect(jsonPath("$.aula.statusPagamento").isEmpty());
    }

    @Test
    void pagar_passaAsAulasParaPago() throws Exception {
        Aula aula = aula(StatusPagamento.PENDENTE);
        limpar();
        consultar(agenda(), "RECEPCAO")
                .andExpect(jsonPath("$[0].statusPagamento").value("PENDENTE"));

        consultar(patch("/pagamentos/" + aula.getPagamento().getId() + "/pagar"), "RECEPCAO");
        limpar();

        consultar(agenda(), "RECEPCAO")
                .andExpect(jsonPath("$[0].statusPagamento").value("PAGO"));
    }

    @Test
    void profissionalSemOutroPapel_recebeNulo_eQuemAcumulaRecebeOValor() throws Exception {
        Aula aula = aula(StatusPagamento.VENCIDO);
        limpar();

        consultar(agenda(), "PROFISSIONAL")
                .andExpect(jsonPath("$[0].id").value(aula.getId()))
                .andExpect(jsonPath("$[0].statusPagamento").isEmpty());
        consultar(get("/aulas/" + aula.getId()), "PROFISSIONAL")
                .andExpect(jsonPath("$.statusPagamento").isEmpty());
        consultar(agenda(), "PROFISSIONAL", "RECEPCAO")
                .andExpect(jsonPath("$[0].statusPagamento").value("VENCIDO"));
        consultar(agenda(), "PROFISSIONAL", "FINANCEIRO")
                .andExpect(jsonPath("$[0].statusPagamento").value("VENCIDO"));
    }

    private MockHttpServletRequestBuilder agenda() {
        return get("/aulas")
                .param("inicio", DIA.toString())
                .param("fim", DIA.toString())
                .param("pacienteId", "" + paciente.getId());
    }

    private ResultActions consultar(MockHttpServletRequestBuilder requisicao, String... papeis) throws Exception {
        return mvc.perform(requisicao.with(user("status@email.com").roles(papeis)))
                .andExpect(status().isOk());
    }

    private void alterar(String rota, String corpo) throws Exception {
        consultar(patch(rota).contentType(MediaType.APPLICATION_JSON).content(corpo), "ADMIN")
                .andExpect(jsonPath("$.statusPagamento").value("VENCIDO"));
        limpar();
    }

    private Aula aula(StatusPagamento status) {
        Pagamento pagamento = new Pagamento();
        pagamento.setPaciente(paciente);
        pagamento.setPlano(plano);
        pagamento.setValor(new BigDecimal("400.00"));
        pagamento.setStatus(status);
        pagamento.setDataVencimento(DIA);
        pagamento.setPeriodoInicio(DIA);
        pagamento.setPeriodoFim(DIA.plusWeeks(3));
        pagamento.setAulasPacote(4);
        em.persist(pagamento);
        Aula aula = new Aula();
        aula.setPaciente(paciente);
        aula.setPagamento(pagamento);
        aula.setData(DIA);
        em.persist(aula);
        return aula;
    }

    private void limpar() {
        em.flush();
        em.clear();
    }
}
