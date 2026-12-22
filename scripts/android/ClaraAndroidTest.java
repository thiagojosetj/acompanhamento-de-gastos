import java.io.IOException;
import java.util.*;

public class ClaraAndroidTest {
    static class Fake implements ClaraAndroid.Bridge {
        String devices = "List of devices attached\nABC123 device usb:1-2 product:test";
        String mapping;
        boolean created, removed, failCreate, keepMapping;
        String usbSerial = "ABC123";
        public String run(String... args) throws Exception {
            List<String> a = List.of(args);
            if (a.equals(List.of("devices", "-l"))) return devices;
            if (a.equals(List.of("-d", "get-serialno"))) return usbSerial;
            if (a.size() < 3 || !a.get(0).equals("-s") || !a.get(1).equals("ABC123"))
                throw new AssertionError("Comando inesperado");
            if (a.equals(List.of("-s", "ABC123", "reverse", "--list")))
                return mapping == null ? "" : "UsbF " + ClaraAndroid.PORT + " " + mapping;
            if (a.equals(List.of("-s", "ABC123", "reverse", "--no-rebind", ClaraAndroid.PORT, ClaraAndroid.PORT))) {
                if (failCreate || mapping != null) throw new IOException();
                created = true; mapping = ClaraAndroid.PORT; return "";
            }
            if (a.equals(List.of("-s", "ABC123", "reverse", "--remove", ClaraAndroid.PORT))) {
                removed = true; if (!keepMapping) mapping = null; return "";
            }
            throw new AssertionError("Comando inesperado");
        }
    }
    static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
    static void rejected(Fake fake) throws Exception {
        try { ClaraAndroid.connect(fake, () -> {}); throw new AssertionError("Aceito indevidamente"); }
        catch (IOException expected) { check(!fake.removed); }
    }
    public static void main(String[] args) throws Exception {
        Fake normal = new Fake();
        normal.devices = "List of devices attached\nABC123 device product:test";
        String serial = ClaraAndroid.connect(normal, () -> {});
        check(normal.created && ClaraAndroid.disconnect(normal, serial) && normal.removed);
        for (String devices : List.of("", "ABC123 unauthorized usb:1", "emulator-5554 device usb:1",
                "192.168.0.1:5555 device product:test", "ABC123 device usb:1\nOTHER device usb:2")) {
            Fake f = new Fake(); f.devices = devices; rejected(f); check(!f.created);
        }
        Fake occupied = new Fake(); occupied.mapping = "tcp:9999"; rejected(occupied);
        check(!occupied.created && occupied.mapping.equals("tcp:9999"));
        Fake changed = new Fake(); serial = ClaraAndroid.connect(changed, () -> {});
        changed.mapping = "tcp:9999"; check(!ClaraAndroid.disconnect(changed, serial) && !changed.removed);
        changed.mapping = ClaraAndroid.PORT; changed.devices = "OTHER device usb:2";
        check(!ClaraAndroid.disconnect(changed, serial) && !changed.removed);
        Fake failed = new Fake(); failed.failCreate = true; rejected(failed); check(!failed.created);
        for (String bad : List.of("emulator-5554", "192.168.1.1:5555", "adb-x._adb-tls-connect._tcp", "unknown")) {
            Fake f = new Fake(); f.usbSerial = bad; f.devices = bad + " device"; rejected(f);
        }
        Fake lingering = new Fake(); serial = ClaraAndroid.connect(lingering, () -> {});
        lingering.keepMapping = true; check(!ClaraAndroid.disconnect(lingering, serial));
        Fake monitored = new Fake(); serial = ClaraAndroid.connect(monitored, () -> {});
        ClaraAndroid.Session session = new ClaraAndroid.Session(monitored, serial);
        session.verify(() -> {});
        try { session.verify(() -> { throw new IOException("private"); }); throw new AssertionError(); }
        catch (IOException expected) { check(true); }
        monitored.mapping = "tcp:9999";
        try { session.verify(() -> {}); throw new AssertionError(); }
        catch (IOException expected) { check(true); }
        check(!session.cleanup() && !session.cleanup() && !monitored.removed);
        check(!ClaraAndroid.publicError(new IOException("private")).contains("private"));
        Fake local = new Fake();
        try { ClaraAndroid.connect(local, () -> { throw new IOException(); }); throw new AssertionError(); }
        catch (IOException expected) { check(!local.created); }
        System.out.println("Testes USB sinteticos passaram.");
    }
}
