package com.example.acquirer_bank.security;

import org.apache.catalina.connector.Connector;

/**
 * Tomcat connector na mTLS portu. Filteri po njemu razlikuju mTLS port od glavnog porta
 * (stvarni port je poznat tek posle starta, pa i kad je u konfiguraciji 0).
 */
public final class MtlsConnector {

    private final Connector connector;

    public MtlsConnector(Connector connector) {
        this.connector = connector;
    }

    public Connector connector() {
        return connector;
    }

    /** Stvarni port; -1 dok server ne startuje. */
    public int port() {
        return connector.getLocalPort();
    }

    public boolean isMtlsPort(int localPort) {
        int port = port();
        return port > 0 && port == localPort;
    }
}
