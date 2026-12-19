package dev.arrow.calccheck;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.os.SystemClock;

/** Explicit component only. Missing packages, signer changes, process death and replay all fail closed. */
public final class CalculatorHandoffActivity extends Activity {
    static final CalculatorReceipt RECEIPT = new CalculatorReceipt();
    public static final String PEER = "dev.arrow.practice.calculator";
    static final String MODE = "dev.arrow.practice.calculator.COMPUTE_VISIBLE";
    private static final int REQUEST = 514;
    private String ticket;
    private static long now() { return SystemClock.elapsedRealtime(); }

    static ComponentName partner(Activity host) throws PackageManager.NameNotFoundException {
        PackageManager pm = host.getPackageManager();
        ComponentName component = new ComponentName(PEER, PEER + ".CalculatorActivity");
        ActivityInfo info = pm.getActivityInfo(component, 0);
        if (!PEER.equals(info.packageName) || !component.getClassName().equals(info.name) ||
                !info.exported || !info.enabled || !info.applicationInfo.enabled ||
                pm.checkSignatures(host.getPackageName(), PEER) != PackageManager.SIGNATURE_MATCH) {
            throw new SecurityException("Unavailable practice calculator");
        }
        return component;
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ticket = getIntent().getStringExtra("ticket");
        if (!RECEIPT.pending(ticket, now())) { finish(); return; }
        // A restored instance can receive an in-flight result but never relaunch an action.
        if (saved != null) return;
        try {
            ComponentName target = partner(this);
            startActivityForResult(new Intent(MODE).setComponent(target).putExtra("ticket", ticket)
                .putExtra("expression", "125 × 8"), REQUEST);
        } catch (Exception invalid) {
            RECEIPT.cancel(ticket); finish();
        }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQUEST || !RECEIPT.pending(ticket, now())) { finish(); return; }
        try {
            partner(this);
            if (result == RESULT_CANCELED) RECEIPT.cancel(ticket);
            else if (result == RESULT_OK && data != null && ticket.equals(data.getStringExtra("ticket")))
                RECEIPT.finish(ticket, now(), true, data.getStringExtra("expression"), data.getStringExtra("displayed"));
            else RECEIPT.finish(ticket, now(), false, null, null);
        } catch (RuntimeException | PackageManager.NameNotFoundException invalid) { RECEIPT.cancel(ticket); }
        finish();
    }
}
