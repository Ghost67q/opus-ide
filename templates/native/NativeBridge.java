package {{package}};

public final class NativeBridge {

    static {
        System.loadLibrary("native");
    }

    private NativeBridge() {}

    public static native String hello();
}
