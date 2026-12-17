package com.theieltsspells.shared.ai;

import java.util.concurrent.CancellationException;

/** Closing the transport is cooperative cancellation, not a guarantee of provider cost reversal. */
public final class AiCancellation {
    private boolean cancelled;
    private boolean timeout;
    private Runnable close;
    public void bind(Runnable action) {
        boolean stop;
        synchronized(this) {close=action;stop=cancelled;}
        if(stop)action.run();
    }
    public void cancel() {
        Runnable action;
        synchronized(this) {cancelled=true;action=close;}
        if(action!=null)action.run();
    }
    public void timeout() {synchronized(this){timeout=true;}cancel();}
    public synchronized boolean cancelled() { return cancelled; }
    public synchronized void check() {
        if(timeout) throw new AiProviderException(AiProviderException.Kind.TRANSIENT,"AI stream timeout");
        if(cancelled || Thread.currentThread().isInterrupted()) throw new CancellationException("Generation cancelled");
    }
}
