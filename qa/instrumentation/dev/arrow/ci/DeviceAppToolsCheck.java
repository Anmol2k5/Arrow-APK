package dev.arrow.ci;

import android.app.Activity;
import android.app.Instrumentation;
import java.lang.reflect.InvocationTargetException;

/** Isolated Java instrumentation APK entry to the disposable emulator-only Kotlin fixture.
 * Its Android-only signature is stable after R8. Production APKs never contain this entry. */
public final class DeviceAppToolsCheck {
    private DeviceAppToolsCheck() {}
    static void run(Instrumentation inst, Activity arrow) throws Throwable {
        try {
            arrow.getClassLoader().loadClass("dev.arrow.apk.DeviceLauncherCheck")
                .getMethod("run", Instrumentation.class, Activity.class).invoke(null, inst, arrow);
        } catch (InvocationTargetException failed) {
            throw failed.getCause();
        }
    }
}
