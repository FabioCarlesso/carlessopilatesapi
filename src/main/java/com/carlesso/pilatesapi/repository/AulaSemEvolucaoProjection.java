package com.carlesso.pilatesapi.repository;

import java.time.LocalDate;
import java.time.LocalTime;

/** Aula sem evolução, realizada ou não: ver {@link AulaRepository#findSemEvolucao}. */
public interface AulaSemEvolucaoProjection {

    Long getAulaId();

    LocalDate getData();

    LocalTime getHorario();

    boolean getRealizada();

    Long getPacienteId();

    String getPacienteNome();

    Long getProfissionalId();

    String getProfissionalNome();
}
