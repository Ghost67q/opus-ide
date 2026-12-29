package opusx.lang;

/**
 * Substituto de java.lang.Runtime.Version, que não existe no
 * Android (nem no 15): o ECJ chama Runtime$Version.parse/compareTo
 * e o SourceVersion chama Runtime.version().feature(). As
 * referências são relocadas para cá por scripts/relocate-javax.py
 * (mesmo tamanho de nome, sem mexer no constant pool).
 */
public final class RuntimeVersion implements Comparable<RuntimeVersion> {

    private final int feature;
    private final String text;

    private RuntimeVersion(int feature, String text) {
        this.feature = feature;
        this.text = text;
    }

    public static RuntimeVersion parse(String version) {
        String value = version == null ? "" : version.trim();
        int feature = 0;
        int i = 0;
        while (i < value.length() && Character.isDigit(value.charAt(i))) {
            feature = feature * 10 + (value.charAt(i) - '0');
            i++;
        }
        // "1.8" é o Java 8 no formato antigo.
        if (feature == 1 && i + 1 < value.length() && value.charAt(i) == '.'
                && Character.isDigit(value.charAt(i + 1))) {
            feature = value.charAt(i + 1) - '0';
        }
        return new RuntimeVersion(feature, value.isEmpty() ? "0" : value);
    }

    public int feature() {
        return feature;
    }

    @Override
    public int compareTo(RuntimeVersion other) {
        return Integer.compare(feature, other == null ? 0 : other.feature);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof RuntimeVersion
                && feature == ((RuntimeVersion) other).feature;
    }

    @Override
    public int hashCode() {
        return feature;
    }

    @Override
    public String toString() {
        return text;
    }
}
