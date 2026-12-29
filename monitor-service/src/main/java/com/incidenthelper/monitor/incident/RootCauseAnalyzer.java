package com.incidenthelper.monitor.incident;

public interface RootCauseAnalyzer {

    RootCauseReport analyze(Incident incident);
}
