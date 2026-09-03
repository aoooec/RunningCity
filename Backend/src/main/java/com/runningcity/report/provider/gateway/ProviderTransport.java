package com.runningcity.report.provider.gateway;

public interface ProviderTransport {
    ProviderTransportResult execute(ProviderCallSpec call);
}
