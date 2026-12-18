package com.rsps1008.fcmguard;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.concurrent.futures.CallbackToFutureAdapter;
import androidx.work.ListenableWorker;
import androidx.work.WorkerParameters;

import com.google.common.util.concurrent.ListenableFuture;

public final class TimelineRecoveryWorker extends ListenableWorker {
    public TimelineRecoveryWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    @NonNull @Override public ListenableFuture<Result> startWork() {
        Handler main = new Handler(Looper.getMainLooper());
        return CallbackToFutureAdapter.getFuture(completer -> {
            long configuredAt = getInputData().getLong(TimelineRecovery.CONFIGURED_AT, 0);
            Runnable cancel = TimelineRecovery.runScheduled(getApplicationContext(), configuredAt, result ->
                    completer.set(result == TimelineRecovery.UNAVAILABLE || result == TimelineRecovery.BUSY
                            ? Result.retry() : Result.success()));
            completer.addCancellationListener(() -> main.post(cancel), Runnable::run);
            return "Timeline recovery";
        });
    }
}
