package com.carlesso.pilatesapi.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.User;
import com.carlesso.pilatesapi.entity.enums.Role;
import com.carlesso.pilatesapi.entity.enums.TipoContrato;
import com.carlesso.pilatesapi.repository.PacienteRepository;
import com.carlesso.pilatesapi.repository.ProfissionalRepository;
import com.carlesso.pilatesapi.repository.RecadoRepository;
import com.carlesso.pilatesapi.repository.UserRepository;
import com.carlesso.pilatesapi.service.JwtService;
import com.carlesso.pilatesapi.support.PostgresTestcontainerSupport;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Recados da equipe (#277) de ponta a ponta, com o JWT de cada papel: a autoria vem do usuário autenticado, a
 * resolução grava quem e quando, os filtros e a exclusão só pelo autor ou pelo ADMIN.
 */
@SpringBootTest
@AutoConfigureMockMvc
class RecadoIntegrationTest extends PostgresTestcontainerSupport {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper mapper;

    @Autowired
    private RecadoRepository recadoRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ProfissionalRepository profissionalRepository;

    @Autowired
    private PacienteRepository pacienteRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    private final List<User> usuarios = new ArrayList<>();
    private User admin;
    private User recepcao;
    private User profissional;
    private User financeiro;
    private Profissional claudia;
    private Profissional camila;
    private Paciente gabi;

    @BeforeEach
    void setUp() {
        admin = usuario("recado-admin@email.com", Role.ADMIN);
        recepcao = usuario("recado-recepcao@email.com", Role.RECEPCAO);
        profissional = usuario("recado-profissional@email.com", Role.PROFISSIONAL);
        financeiro = usuario("recado-financeiro@email.com", Role.FINANCEIRO);
        claudia = profissionalRepository.save(profissional("Claudia", 1));
        camila = profissionalRepository.save(profissional("Camila", 2));
        gabi = pacienteRepository.save(paciente());
    }

    // As requisições comitam: sem limpar, os recados e cadastros vazariam para os demais testes do container.
    @AfterEach
    void tearDown() {
        recadoRepository.deleteAll();
        pacienteRepository.delete(gabi);
        profissionalRepository.deleteAll(List.of(claudia, camila));
        userRepository.deleteAll(usuarios);
        usuarios.clear();
    }

    @Test
    void profissionalCriaRecados_eRecepcaoResolve() throws Exception {
        long geral = id(criar(profissional, corpo("Reunião sexta", null, null, null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.criadoPor").value(profissional.getEmail()))
                .andExpect(jsonPath("$.resolvido").value(false))
                .andExpect(jsonPath("$.profissionalId").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString());
        long paraCamila = id(criar(profissional, corpo("Gabi retorna 09/12", camila.getId(), gabi.getId(), null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.profissionalNome").value("Camila"))
                .andExpect(jsonPath("$.pacienteNome").value("Gabi"))
                .andReturn()
                .getResponse()
                .getContentAsString());

        for (long id : List.of(geral, paraCamila)) {
            mvc.perform(patch("/recados/" + id + "/resolver").header(HttpHeaders.AUTHORIZATION, bearer(recepcao)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.resolvido").value(true))
                    .andExpect(jsonPath("$.resolvidoPor").value(recepcao.getEmail()))
                    .andExpect(jsonPath("$.resolvidoEm").isNotEmpty());
        }

        listar(financeiro, "").andExpect(jsonPath("$.length()").value(0));
        listar(financeiro, "?situacao=RESOLVIDO")
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void resolverDeNovo_retorna409_eReabrirLimpaAResolucao() throws Exception {
        long id = id(criar(recepcao, corpo("Raquel Abati - contato janeiro", null, null, null))
                .andReturn()
                .getResponse()
                .getContentAsString());
        mvc.perform(patch("/recados/" + id + "/resolver").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk());
        mvc.perform(patch("/recados/" + id + "/resolver").header(HttpHeaders.AUTHORIZATION, bearer(recepcao)))
                .andExpect(status().isConflict());

        mvc.perform(patch("/recados/" + id + "/reabrir").header(HttpHeaders.AUTHORIZATION, bearer(profissional)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvido").value(false))
                .andExpect(jsonPath("$.resolvidoPor").doesNotExist())
                .andExpect(jsonPath("$.resolvidoEm").doesNotExist());
        mvc.perform(patch("/recados/" + id + "/reabrir").header(HttpHeaders.AUTHORIZATION, bearer(profissional)))
                .andExpect(status().isConflict());
    }

    @Test
    void filtroPorData_trazSemLembreteEOsDeLembreteAteOdia() throws Exception {
        criar(recepcao, corpo("Gabi retorna 09/12", null, null, LocalDate.of(2026, 12, 9)));
        criar(recepcao, corpo("Sem data", null, null, null));

        listar(recepcao, "?data=2026-12-09")
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].texto").value("Gabi retorna 09/12"));
        listar(recepcao, "?data=2026-12-08")
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].texto").value("Sem data"));
    }

    @Test
    void filtrosPorProfissionalEPaciente() throws Exception {
        criar(recepcao, corpo("Para Claudia", claudia.getId(), null, null));
        criar(recepcao, corpo("Para Camila sobre Gabi", camila.getId(), gabi.getId(), null));
        criar(recepcao, corpo("Geral", null, null, null));

        listar(profissional, "?profissionalId=" + claudia.getId())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].texto").value("Para Claudia"));
        listar(profissional, "?pacienteId=" + gabi.getId())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].texto").value("Para Camila sobre Gabi"));
        listar(profissional, "?situacao=TODOS").andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void editar_substituiOConteudo_eQualquerPapelDaEquipeEdita() throws Exception {
        long id = id(criar(recepcao, corpo("Vagner 04/12 não vem", camila.getId(), null, null))
                .andReturn()
                .getResponse()
                .getContentAsString());

        mvc.perform(put("/recados/" + id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(financeiro))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpo("Vagner 05/12 não vem", null, null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.texto").value("Vagner 05/12 não vem"))
                .andExpect(jsonPath("$.profissionalId").doesNotExist())
                .andExpect(jsonPath("$.criadoPor").value(recepcao.getEmail()))
                .andExpect(jsonPath("$.alteradoPor").value(financeiro.getEmail()));
    }

    @Test
    void validacao_textoVazioOuLongo_retorna400_eDestinatarioInexistente_retorna404() throws Exception {
        criar(recepcao, corpo("  ", null, null, null)).andExpect(status().isBadRequest());
        criar(recepcao, corpo("x".repeat(501), null, null, null)).andExpect(status().isBadRequest());
        criar(recepcao, corpo("Fantasma", 999_999L, null, null)).andExpect(status().isNotFound());
        assertThat(recadoRepository.count()).isZero();
    }

    @Test
    void excluir_soOAutorOuOAdmin() throws Exception {
        long id = id(criar(profissional, corpo("Do profissional", null, null, null))
                .andReturn()
                .getResponse()
                .getContentAsString());
        long outro = id(criar(profissional, corpo("Outro do profissional", null, null, null))
                .andReturn()
                .getResponse()
                .getContentAsString());

        mvc.perform(delete("/recados/" + id).header(HttpHeaders.AUTHORIZATION, bearer(recepcao)))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/recados/" + id).header(HttpHeaders.AUTHORIZATION, bearer(profissional)))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/recados/" + outro).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNoContent());
        assertThat(recadoRepository.count()).isZero();
    }

    @Test
    void paciente_naoAcessaRecados() throws Exception {
        User paciente = usuario("recado-paciente@email.com", Role.PACIENTE);

        listar(paciente, "").andExpect(status().isForbidden());
        criar(paciente, corpo("Não pode", null, null, null)).andExpect(status().isForbidden());
    }

    private ResultActions criar(User autor, String corpo) throws Exception {
        return mvc.perform(post("/recados")
                .header(HttpHeaders.AUTHORIZATION, bearer(autor))
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpo));
    }

    private ResultActions listar(User user, String query) throws Exception {
        return mvc.perform(get("/recados" + query).header(HttpHeaders.AUTHORIZATION, bearer(user)));
    }

    private String corpo(String texto, Long profissionalId, Long pacienteId, LocalDate dataLembrete) {
        var corpo = mapper.createObjectNode();
        corpo.put("texto", texto);
        corpo.put("profissionalId", profissionalId);
        corpo.put("pacienteId", pacienteId);
        corpo.put("dataLembrete", dataLembrete != null ? dataLembrete.toString() : null);
        return corpo.toString();
    }

    private long id(String json) {
        JsonNode no = mapper.readTree(json);
        return no.get("id").asLong();
    }

    private User usuario(String email, Role papel) {
        User user = new User();
        user.setName("Usuário Recado");
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode("senha1234"));
        user.setRoles(Set.of(papel));
        user.setAtivo(true);
        User salvo = userRepository.save(user);
        usuarios.add(salvo);
        return salvo;
    }

    private String bearer(User user) {
        return "Bearer " + jwtService.generateToken(user);
    }

    private static Profissional profissional(String nome, int n) {
        Profissional profissional = new Profissional();
        profissional.setNome(nome);
        profissional.setEmail(nome.toLowerCase() + "@recado.com");
        profissional.setCpf(String.format("5%010d", n));
        profissional.setTipoContrato(TipoContrato.AUTONOMO);
        profissional.setPercentualPagamentoAula(new BigDecimal("45.00"));
        profissional.setDataInicio(LocalDate.of(2026, 1, 1));
        return profissional;
    }

    private static Paciente paciente() {
        Paciente paciente = new Paciente();
        paciente.setNome("Gabi");
        paciente.setEmail("gabi@recado.com");
        paciente.setCpf("50000000099");
        paciente.setTelefone("(45) 99999-0001");
        return paciente;
    }
}
