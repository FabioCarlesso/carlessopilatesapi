-- Bloqueio da agenda do profissional (#274, épico FE #328).
--
-- O fisio bloqueia horários da própria agenda (atendimento em outro local, família, treino, compromisso pessoal), sem
-- precisar dizer o motivo, de forma avulsa ou toda semana. O bloqueio continua informativo, como o do estúdio: avisa a
-- agenda, não recusa aula.
--
-- profissional_id: nulo = estúdio inteiro (todos os bloqueios existentes); preenchido = só a agenda desse profissional.
-- dias_semana: nulo = avulso (cada dia de data_inicio a data_fim); preenchido = recorrente, só nos dias listados
--   (nomes de java.time.DayOfWeek separados por vírgula, ex.: 'TUESDAY,THURSDAY').
-- data_fim: nula só no recorrente sem fim, que vale até ser encerrado (encerrar = preencher data_fim).
-- motivo: opcional no bloqueio de profissional; o do estúdio continua obrigatório.
ALTER TABLE bloqueios_agenda ADD COLUMN profissional_id BIGINT REFERENCES profissionais (id);
ALTER TABLE bloqueios_agenda ADD COLUMN dias_semana VARCHAR(80);
ALTER TABLE bloqueios_agenda ALTER COLUMN motivo DROP NOT NULL;
ALTER TABLE bloqueios_agenda ALTER COLUMN data_fim DROP NOT NULL;

ALTER TABLE bloqueios_agenda ADD CONSTRAINT ck_bloqueios_agenda_motivo_estudio
    CHECK (motivo IS NOT NULL OR profissional_id IS NOT NULL);
ALTER TABLE bloqueios_agenda ADD CONSTRAINT ck_bloqueios_agenda_fim_avulso
    CHECK (data_fim IS NOT NULL OR dias_semana IS NOT NULL);
ALTER TABLE bloqueios_agenda ADD CONSTRAINT ck_bloqueios_agenda_periodo
    CHECK (data_fim IS NULL OR data_fim >= data_inicio);
-- Feriado é do estúdio e avulso: só ele marca aulas como realizadas (#244), e só pode fazê-lo para todos.
ALTER TABLE bloqueios_agenda ADD CONSTRAINT ck_bloqueios_agenda_feriado_estudio
    CHECK (tipo <> 'FERIADO' OR (profissional_id IS NULL AND dias_semana IS NULL));

CREATE INDEX idx_bloqueios_agenda_profissional ON bloqueios_agenda (profissional_id);
