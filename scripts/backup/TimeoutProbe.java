import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** Test-only: verifies the watchdog against a subprocess confirmed to be blocked. */
public final class TimeoutProbe {
    private TimeoutProbe() { }

    public static void main(String[] args) throws Exception {
        if (args.length == 1) {
            System.err.println("Synthetic diagnostic before readiness");
            System.out.println("READY");
            System.out.flush();
            Thread.sleep(30000);
            return;
        }
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process child = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), "TimeoutProbe", "child")
                // Only stdout carries the handshake. A JVM can emit diagnostics before main.
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try {
            String ready = new BufferedReader(new InputStreamReader(child.getInputStream())).readLine();
            if (!"READY".equals(ready) || !child.isAlive()) throw new AssertionError("Child did not start and block");
            Method watchdog = FinanceBackup.class.getDeclaredMethod("limitRuntime", Process.class);
            watchdog.setAccessible(true);
            long started = System.nanoTime();
            watchdog.invoke(null, child);
            if (!child.waitFor(8, TimeUnit.SECONDS)) throw new AssertionError("Child still running after timeout");
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            if (child.exitValue() == 0 || elapsedMs < 1000 || elapsedMs > 7000) throw new AssertionError("Watchdog did not cancel after the expected delay");
            System.out.println("watchdog stopped a blocking process");
        } finally {
            if (child.isAlive()) child.destroyForcibly();
        }
    }
}
