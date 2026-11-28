package com.cmp.ngw.infrastructure.configuration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ngw")
public class NgwProperties {

    private final Worker worker = new Worker();
    private final Smtp smtp = new Smtp();

    public Worker getWorker() { return worker; }
    public Smtp getSmtp() { return smtp; }

    public static class Worker {
        private boolean enabled;
        private long fixedDelayMs = 15000;
        private int batchSize = 10;
        private int maxAttempts = 3;
        private long backoffBaseMs = 2000;
        private long backoffMaxMs = 300000;
        private long staleProcessingThresholdMs = 300000;
        private long recoveryDelayMs = 60000;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public long getFixedDelayMs() { return fixedDelayMs; }
        public void setFixedDelayMs(long fixedDelayMs) { this.fixedDelayMs = fixedDelayMs; }
        public int getBatchSize() { return batchSize; }
        public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
        public int getMaxAttempts() { return maxAttempts; }
        public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
        public long getBackoffBaseMs() { return backoffBaseMs; }
        public void setBackoffBaseMs(long backoffBaseMs) { this.backoffBaseMs = backoffBaseMs; }
        public long getBackoffMaxMs() { return backoffMaxMs; }
        public void setBackoffMaxMs(long backoffMaxMs) { this.backoffMaxMs = backoffMaxMs; }
        public long getStaleProcessingThresholdMs() { return staleProcessingThresholdMs; }
        public void setStaleProcessingThresholdMs(long staleProcessingThresholdMs) { this.staleProcessingThresholdMs = staleProcessingThresholdMs; }
        public long getRecoveryDelayMs() { return recoveryDelayMs; }
        public void setRecoveryDelayMs(long recoveryDelayMs) { this.recoveryDelayMs = recoveryDelayMs; }
    }

    public static class Smtp {
        private String from = "";
        private final ConnectivityCheck connectivityCheck = new ConnectivityCheck();

        public String getFrom() { return from; }
        public void setFrom(String from) { this.from = from; }
        public ConnectivityCheck getConnectivityCheck() { return connectivityCheck; }

        public static class ConnectivityCheck {
            private boolean enabled;
            public boolean isEnabled() { return enabled; }
            public void setEnabled(boolean enabled) { this.enabled = enabled; }
        }
    }
}
