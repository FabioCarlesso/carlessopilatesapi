package com.carlesso.pilatesapi.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.User;
import com.carlesso.pilatesapi.entity.enums.Role;
import com.carlesso.pilatesapi.entity.enums.TipoContrato;
import com.carlesso.pilatesapi.repository.ProfissionalRepository;
import com.carlesso.pilatesapi.repository.UserRepository;
import com.carlesso.pilatesapi.service.JwtService;
import com.carlesso.pilatesapi.support.PostgresTestcontainerSupport;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Vínculo do usuário com o cadastro de profissional (#255), de ponta a ponta: rotas, {@code GET /users/me} e a
 * unicidade parcial da V54.
 */
@SpringBootTest
@AutoConfigureMockMvc
class UserProfissionalVinculoIntegrationTest extends PostgresTestcontainerSupport {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ProfissionalRepository profissionalRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    private final List<Long> usuarios = new ArrayList<>();
    private final List<Long> profissionais = new ArrayList<>();

    // Os registros comitam (as chamadas HTTP não rodam numa transação de teste) e o usuário tem FK para o
    // profissional: apagar os usuários antes dos profissionais, sem vazar para os demais testes do container.
    @AfterEach
    void limpar() {
        userRepository.deleteAllById(usuarios);
        profissionalRepository.deleteAllById(profissionais);
        usuarios.clear();
        profissionais.clear();
    }

    @Test
    void patchProfissional_vinculaEMeDevolveOProfissional() throws Exception {
        User admin = usuario("admin-vinculo@email.com", Role.ADMIN);
        User camila = usuario("camila-vinculo@email.com", Role.PROFISSIONAL);
        Profissional profissional = profissional("Camila Vínculo", "90000000551");

        mvc.perform(patch("/users/{id}/profissional", camila.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"profissionalId\": " + profissional.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profissionalId").value(profissional.getId()))
                .andExpect(jsonPath("$.profissionalNome").value("Camila Vínculo"));

        mvc.perform(get("/users/me").header(HttpHeaders.AUTHORIZATION, bearer(camila)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profissionalId").value(profissional.getId()))
                .andExpect(jsonPath("$.profissionalNome").value("Camila Vínculo"));

        mvc.perform(get("/users").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id == " + camila.getId() + ")].profissionalId")
                        .value(profissional.getId().intValue()));
    }

    @Test
    void loginERefresh_devolvemOProfissionalVinculado() throws Exception {
        User admin = usuario("admin-vinculo@email.com", Role.ADMIN);
        User camila = usuario("camila-login-vinculo@email.com", Role.PROFISSIONAL);
        Profissional profissional = profissional("Camila Login", "90000000556");
        vincular(admin, camila, profissional).andExpect(status().isOk());

        String login = mvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"camila-login-vinculo@email.com\", \"password\": \"senha1234\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.profissionalId").value(profissional.getId()))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String refreshToken = login.replaceAll(".*\"refreshToken\":\"([^\"]+)\".*", "$1");

        mvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\": \"" + refreshToken + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.profissionalId").value(profissional.getId()))
                .andExpect(jsonPath("$.user.profissionalNome").value("Camila Login"));
    }

    @Test
    void patchProfissional_jaVinculadoAOutroUsuario_deveRetornar409() throws Exception {
        User admin = usuario("admin-vinculo@email.com", Role.ADMIN);
        User primeiro = usuario("primeiro-vinculo@email.com", Role.PROFISSIONAL);
        User segundo = usuario("segundo-vinculo@email.com", Role.PROFISSIONAL);
        Profissional profissional = profissional("Paula Vínculo", "90000000552");
        vincular(admin, primeiro, profissional).andExpect(status().isOk());

        vincular(admin, segundo, profissional).andExpect(status().isConflict());

        assertThat(userRepository.findById(segundo.getId()).orElseThrow().getProfissional())
                .isNull();
    }

    @Test
    void patchProfissional_usuarioSemPapelProfissional_deveRetornar422() throws Exception {
        User admin = usuario("admin-vinculo@email.com", Role.ADMIN);
        User recepcao = usuario("recepcao-vinculo@email.com", Role.RECEPCAO);
        Profissional profissional = profissional("Rita Vínculo", "90000000553");

        vincular(admin, recepcao, profissional).andExpect(status().isUnprocessableContent());
    }

    @Test
    void patchProfissional_semOCampo_deveRetornar400() throws Exception {
        User admin = usuario("admin-vinculo@email.com", Role.ADMIN);
        User camila = usuario("camila-vinculo@email.com", Role.PROFISSIONAL);

        mvc.perform(patch("/users/{id}/profissional", camila.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void patchProfissional_null_removeOVinculo() throws Exception {
        User admin = usuario("admin-vinculo@email.com", Role.ADMIN);
        User camila = usuario("camila-vinculo@email.com", Role.PROFISSIONAL);
        Profissional profissional = profissional("Camila Vínculo", "90000000554");
        vincular(admin, camila, profissional).andExpect(status().isOk());

        mvc.perform(patch("/users/{id}/profissional", camila.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"profissionalId\": null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profissionalId").doesNotExist());
    }

    @Test
    void criarEAtualizar_comProfissionalId_vinculaERemoverPapelLimpa() throws Exception {
        User admin = usuario("admin-vinculo@email.com", Role.ADMIN);
        Profissional profissional = profissional("Claudia Vínculo", "90000000555");

        String criado = mvc.perform(post("/users")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                """
                                {"name": "Claudia", "email": "claudia-vinculo@email.com", "password": "senha1234",
                                 "roles": ["PROFISSIONAL"], "profissionalId": %d}
                                """
                                        .formatted(profissional.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.profissionalId").value(profissional.getId()))
                .andReturn()
                .getResponse()
                .getContentAsString();
        Long id = Long.valueOf(criado.replaceAll(".*\"id\":(\\d+).*", "$1"));
        usuarios.add(id);

        mvc.perform(put("/users/{id}", id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\": [\"RECEPCAO\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profissionalId").doesNotExist());
    }

    private org.springframework.test.web.servlet.ResultActions vincular(User admin, User user, Profissional p)
            throws Exception {
        return mvc.perform(patch("/users/{id}/profissional", user.getId())
                .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"profissionalId\": " + p.getId() + "}"));
    }

    private User usuario(String email, Role role) {
        User user = new User();
        user.setName("Usuário Vínculo");
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode("senha1234"));
        user.setRoles(Set.of(role));
        User salvo = userRepository.save(user);
        usuarios.add(salvo.getId());
        return salvo;
    }

    private Profissional profissional(String nome, String cpf) {
        Profissional profissional = new Profissional();
        profissional.setNome(nome);
        profissional.setCpf(cpf);
        profissional.setEmail("vinculo-" + cpf + "@email.com");
        profissional.setTipoContrato(TipoContrato.PJ);
        profissional.setPercentualPagamentoAula(new BigDecimal("40.00"));
        profissional.setDataInicio(LocalDate.of(2026, 1, 1));
        profissional.setNumeroRegistro("123456-F");
        Profissional salvo = profissionalRepository.save(profissional);
        profissionais.add(salvo.getId());
        return salvo;
    }

    private String bearer(User user) {
        return "Bearer " + jwtService.generateToken(user);
    }
}
