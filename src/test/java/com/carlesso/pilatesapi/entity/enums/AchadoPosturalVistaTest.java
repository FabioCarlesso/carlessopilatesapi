package com.carlesso.pilatesapi.entity.enums;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class AchadoPosturalVistaTest {

    private static List<String> rotulos(VistaPostural vista) {
        return AchadoPosturalVista.daVista(vista).stream()
                .map(AchadoPosturalVista::getRotulo)
                .toList();
    }

    @Test
    void frente_temOsAchadosDaListaDaClinica() {
        assertThat(rotulos(VistaPostural.FRENTE))
                .containsExactly(
                        "Rotação cervical",
                        "Inclinação cervical",
                        "Rotação de punho",
                        "Desalinhamento de quadril",
                        "Desalinhamento dos ombros",
                        "Triângulo de Tales assimétrico",
                        "Pé abduto",
                        "Pé aduto",
                        "Geno valgo",
                        "Geno varo");
    }

    @Test
    void costas_temOsAchadosDaListaDaClinica() {
        assertThat(rotulos(VistaPostural.COSTAS))
                .containsExactly(
                        "Rotação cervical",
                        "Inclinação cervical",
                        "Escoliose cervical",
                        "Escoliose torácica",
                        "Escoliose lombar",
                        "Pé valgo",
                        "Pé varo",
                        "Encurtamento de trapézio",
                        "Protração escapular",
                        "Retração escapular",
                        "Depressão escapular");
    }

    @Test
    void laterais_temAMesmaListaComOs14Achados() {
        assertThat(rotulos(VistaPostural.LADO_DIREITO))
                .hasSize(14)
                .containsExactlyElementsOf(rotulos(VistaPostural.LADO_ESQUERDO))
                .startsWith("Retificação cervical")
                .endsWith("Rotação interna de ombros (RIO)");
    }

    @Test
    void todaConstante_temVistaRotuloEEstaAtiva() {
        assertThat(AchadoPosturalVista.values()).allSatisfy(achado -> {
            assertThat(achado.getVistas()).isNotEmpty();
            assertThat(achado.getRotulo()).isNotBlank();
            assertThat(achado.isAtiva()).isTrue();
        });
    }

    @Test
    void rotulos_saoUnicos() {
        assertThat(Arrays.stream(AchadoPosturalVista.values()).map(AchadoPosturalVista::getRotulo))
                .doesNotHaveDuplicates();
    }

    @Test
    void exigirDaVista_aceitaAchadoDaVista() {
        assertThat(AchadoPosturalVista.exigirDaVista("ROTACAO_CERVICAL", VistaPostural.COSTAS))
                .isEqualTo("ROTACAO_CERVICAL");
    }

    @Test
    void exigirDaVista_recusaNuloInvalidoEOutraVista() {
        assertThatThrownBy(() -> AchadoPosturalVista.exigirDaVista(null, VistaPostural.FRENTE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nulo");
        assertThatThrownBy(() -> AchadoPosturalVista.exigirDaVista("XYZ", VistaPostural.FRENTE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Opção inválida em achados");
        assertThatThrownBy(() -> AchadoPosturalVista.exigirDaVista("PE_CALCANEO", VistaPostural.FRENTE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Achado PE_CALCANEO não pertence à vista FRENTE da análise postural");
    }
}
