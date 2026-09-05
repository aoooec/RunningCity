package com.runningcity.report.provider.gateway;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Allows exactly one outbound provider request for an explicitly isolated smoke run. */
public final class OneShotProviderTransport implements ProviderTransport {
    private final ProviderTransport delegate;
    private final AtomicBoolean consumed = new AtomicBoolean();

    public OneShotProviderTransport(ProviderTransport delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public ProviderTransportResult execute(ProviderCallSpec call) {
        if (!consumed.compareAndSet(false, true)) {
            throw new IllegalStateException("provider one-shot call budget exhausted");
        }
        return delegate.execute(call);
    }

    public int providerCallCount() {
        return consumed.get() ? 1 : 0;
    }
}
