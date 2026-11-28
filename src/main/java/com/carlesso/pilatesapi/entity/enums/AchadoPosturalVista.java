package com.carlesso.pilatesapi.entity.enums;

import static com.carlesso.pilatesapi.entity.enums.VistaPostural.COSTAS;
import static com.carlesso.pilatesapi.entity.enums.VistaPostural.FRENTE;
import static com.carlesso.pilatesapi.entity.enums.VistaPostural.LADO_DIREITO;
import static com.carlesso.pilatesapi.entity.enums.VistaPostural.LADO_ESQUERDO;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Achados posturais da análise postural (simetrógrafo), separados pela vista em que são observados (#256).
 *
 * <p>Diferente de {@link AchadoPostural} (lista única da avaliação fisioterapêutica e da reavaliação), cada constante
 * declara as vistas em que aparece; um achado comum a mais de uma vista (ex.: rotação cervical, na frente e nas
 * costas) é uma constante só. A análise postural só aceita os achados da própria vista.
 *
 * <p>Segue a regra de evolução de {@link OpcaoAvaliacao}: nunca apagar nem renomear uma constante; aposentar com
 * {@code ativa = false}.
 */
public enum AchadoPosturalVista implements OpcaoAvaliacao {
    // Frente e costas
    ROTACAO_CERVICAL("Rotação cervical", FRENTE, COSTAS),
    INCLINACAO_CERVICAL("Inclinação cervical", FRENTE, COSTAS),

    // Frente (anterior)
    ROTACAO_DE_PUNHO("Rotação de punho", FRENTE),
    DESALINHAMENTO_DE_QUADRIL("Desalinhamento de quadril", FRENTE),
    DESALINHAMENTO_DOS_OMBROS("Desalinhamento dos ombros", FRENTE),
    TRIANGULO_DE_TALES_ASSIMETRICO("Triângulo de Tales assimétrico", FRENTE),
    PE_ABDUTO("Pé abduto", FRENTE),
    PE_ADUTO("Pé aduto", FRENTE),
    GENO_VALGO("Geno valgo", FRENTE),
    GENO_VARO("Geno varo", FRENTE),

    // Costas (posterior)
    ESCOLIOSE_CERVICAL("Escoliose cervical", COSTAS),
    ESCOLIOSE_TORACICA("Escoliose torácica", COSTAS),
    ESCOLIOSE_LOMBAR("Escoliose lombar", COSTAS),
    PE_VALGO("Pé valgo", COSTAS),
    PE_VARO("Pé varo", COSTAS),
    ENCURTAMENTO_DE_TRAPEZIO("Encurtamento de trapézio", COSTAS),
    PROTRACAO_ESCAPULAR("Protração escapular", COSTAS),
    RETRACAO_ESCAPULAR("Retração escapular", COSTAS),
    DEPRESSAO_ESCAPULAR("Depressão escapular", COSTAS),

    // Laterais (direita e esquerda)
    RETIFICACAO_CERVICAL("Retificação cervical", LADO_DIREITO, LADO_ESQUERDO),
    HIPERLORDOSE_CERVICAL("Hiperlordose cervical", LADO_DIREITO, LADO_ESQUERDO),
    HIPERCIFOSE_TORACICA("Hipercifose torácica", LADO_DIREITO, LADO_ESQUERDO),
    HIPERLORDOSE_LOMBAR("Hiperlordose lombar", LADO_DIREITO, LADO_ESQUERDO),
    GENO_FLEXO("Geno flexo", LADO_DIREITO, LADO_ESQUERDO),
    GENO_RECURVADO("Geno recurvado", LADO_DIREITO, LADO_ESQUERDO),
    ANTEVERSAO_DE_QUADRIL("Anteversão de quadril", LADO_DIREITO, LADO_ESQUERDO),
    RETROVERSAO_DE_QUADRIL("Retroversão de quadril", LADO_DIREITO, LADO_ESQUERDO),
    PE_PLANO("Pé plano", LADO_DIREITO, LADO_ESQUERDO),
    PE_CAVO("Pé cavo", LADO_DIREITO, LADO_ESQUERDO),
    PE_CALCANEO("Pé calcâneo", LADO_DIREITO, LADO_ESQUERDO),
    PE_EQUINO("Pé equino", LADO_DIREITO, LADO_ESQUERDO),
    PROTRUSAO_ABDOMINAL("Protrusão abdominal", LADO_DIREITO, LADO_ESQUERDO),
    ROTACAO_INTERNA_DE_OMBROS("Rotação interna de ombros (RIO)", LADO_DIREITO, LADO_ESQUERDO);

    private static final Map<String, AchadoPosturalVista> POR_VALOR =
            Arrays.stream(values()).collect(Collectors.toMap(Enum::name, Function.identity()));

    private final String rotulo;
    private final boolean ativa;
    private final Set<VistaPostural> vistas;

    AchadoPosturalVista(String rotulo, VistaPostural primeira, VistaPostural... demais) {
        this.rotulo = rotulo;
        this.ativa = true;
        this.vistas = EnumSet.of(primeira, demais);
    }

    @Override
    public String getRotulo() {
        return rotulo;
    }

    @Override
    public boolean isAtiva() {
        return ativa;
    }

    public Set<VistaPostural> getVistas() {
        return Set.copyOf(vistas);
    }

    public boolean pertenceA(VistaPostural vista) {
        return vistas.contains(vista);
    }

    /** Achados da vista, inclusive os aposentados, na ordem de exibição. */
    public static List<AchadoPosturalVista> daVista(VistaPostural vista) {
        return Arrays.stream(values()).filter(a -> a.pertenceA(vista)).toList();
    }

    /**
     * Devolve o valor se ele é um achado da vista — ativo ou aposentado, para que a edição de um registro antigo que
     * reenvia o valor não falhe.
     *
     * @throws IllegalArgumentException (400) para valor nulo, fora do enum ou de outra vista
     */
    public static String exigirDaVista(String valor, VistaPostural vista) {
        if (valor == null) {
            throw new IllegalArgumentException("achados não aceita valor nulo");
        }
        AchadoPosturalVista achado = POR_VALOR.get(valor);
        if (achado == null) {
            throw new IllegalArgumentException("Opção inválida em achados: '" + valor + "'");
        }
        if (!achado.pertenceA(vista)) {
            throw new IllegalArgumentException(
                    "Achado " + valor + " não pertence à vista " + vista + " da análise postural");
        }
        return achado.name();
    }
}
