package com.moddingfromamod.species.mesh;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.internal.LazilyParsedNumber;

/**
 * <b>Python's {@code json.dump}, byte for byte</b>, and the few Python number rules the game steps' port needs
 *. The prototype writes its files with {@code json.dump(obj, f, indent=1)} (or no indent); a Python float is
 * written as {@code repr} (the shortest digits, {@code 1e-05} / {@code 1e+16} past Python's thresholds) and an int as
 * an int, so a number keeps the type it has in Python: a value this port computed is a {@link Double} (a Python
 * float), a value read and never touched keeps its text ({@code 0} stays an int, {@code 0.0} a float).
 */
final class PyJson {

    private PyJson() {
    }

    /** {@code json.dumps(o, indent=1)} ({@code indent} 1) or {@code json.dumps(o)} ({@code indent} -1). */
    static String dumps(JsonElement o, int indent) {
        StringBuilder sb = new StringBuilder();
        write(sb, o, indent, 0);
        return sb.toString();
    }

    private static void write(StringBuilder sb, JsonElement o, int indent, int level) {
        if (o == null || o.isJsonNull()) {
            sb.append("null");
        } else if (o.isJsonPrimitive()) {
            JsonPrimitive p = o.getAsJsonPrimitive();
            if (p.isBoolean()) {
                sb.append(p.getAsBoolean() ? "true" : "false");
            } else if (p.isNumber()) {
                sb.append(number(p.getAsNumber()));
            } else {
                string(sb, p.getAsString());
            }
        } else if (o.isJsonArray()) {
            JsonArray a = o.getAsJsonArray();
            if (a.isEmpty()) {
                sb.append("[]");
                return;
            }
            sb.append('[');
            for (int i = 0; i < a.size(); i++) {
                if (i > 0) {
                    sb.append(indent >= 0 ? "," : ", ");
                }
                newline(sb, indent, level + 1);
                write(sb, a.get(i), indent, level + 1);
            }
            newline(sb, indent, level);
            sb.append(']');
        } else {
            JsonObject m = o.getAsJsonObject();
            if (m.size() == 0) {
                sb.append("{}");
                return;
            }
            sb.append('{');
            boolean first = true;
            for (Map.Entry<String, JsonElement> e : m.entrySet()) {
                if (!first) {
                    sb.append(indent >= 0 ? "," : ", ");
                }
                first = false;
                newline(sb, indent, level + 1);
                string(sb, e.getKey());
                sb.append(": ");
                write(sb, e.getValue(), indent, level + 1);
            }
            newline(sb, indent, level);
            sb.append('}');
        }
    }

    private static void newline(StringBuilder sb, int indent, int level) {
        if (indent >= 0) {
            sb.append('\n');
            sb.append(" ".repeat(indent * level));
        }
    }

    /** ensure_ascii: what Python's encoder escapes. */
    private static void string(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20 || c > 0x7e) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }

    /** A number as Python writes it: an int as an int, a float as {@code repr}. */
    static String number(Number n) {
        if (n instanceof Double || n instanceof Float) {
            return repr(n.doubleValue());
        }
        if (n instanceof LazilyParsedNumber) {
            String s = n.toString();
            if (isIntText(s)) {
                return new BigInteger(s).toString();
            }
            return repr(Double.parseDouble(s));
        }
        return n.toString();
    }

    static boolean isIntText(String s) {
        return s.indexOf('.') < 0 && s.indexOf('e') < 0 && s.indexOf('E') < 0;
    }

    /** True when this JSON value is a Python int (read as one, or made as one). */
    static boolean isInt(JsonElement e) {
        Number n = e.getAsNumber();
        if (n instanceof Double || n instanceof Float) {
            return false;
        }
        return !(n instanceof LazilyParsedNumber) || isIntText(n.toString());
    }

    /** Python's {@code repr(float)}. */
    static String repr(double d) {
        if (Double.isNaN(d)) {
            return "NaN";
        }
        if (Double.isInfinite(d)) {
            return d > 0 ? "Infinity" : "-Infinity";
        }
        String sign = (Double.doubleToRawLongBits(d) < 0) ? "-" : "";
        double a = Math.abs(d);
        if (a == 0) {
            return sign + "0.0";
        }
        // Java's Double.toString gives the shortest digits that read back (JDK 19+), as Python's repr does
        BigDecimal b = new BigDecimal(Double.toString(a)).stripTrailingZeros();
        // Java keeps two digits where one would do near the subnormal floor (4.9E-324 where Python writes 5e-324):
        // take the shortest correctly rounded digits that still read back
        if (b.precision() > 1 && readsBack(a, b.precision() - 1)) {
            for (int p = 1; p < b.precision(); p++) {
                if (readsBack(a, p)) {
                    b = new BigDecimal(a).round(new java.math.MathContext(p, RoundingMode.HALF_EVEN)).stripTrailingZeros();
                    break;
                }
            }
        }
        String digits = b.unscaledValue().toString();
        int decpt = digits.length() - b.scale();          // value = 0.digits x 10^decpt
        StringBuilder sb = new StringBuilder(sign);
        if (decpt <= -4 || decpt > 16) {
            sb.append(digits.charAt(0));
            if (digits.length() > 1) {
                sb.append('.').append(digits, 1, digits.length());
            }
            int e = decpt - 1;
            sb.append('e').append(e < 0 ? '-' : '+');
            String es = Integer.toString(Math.abs(e));
            if (es.length() < 2) {
                sb.append('0');
            }
            sb.append(es);
        } else if (decpt <= 0) {
            sb.append("0.").append("0".repeat(-decpt)).append(digits);
        } else if (decpt >= digits.length()) {
            sb.append(digits).append("0".repeat(decpt - digits.length())).append(".0");
        } else {
            sb.append(digits, 0, decpt).append('.').append(digits, decpt, digits.length());
        }
        return sb.toString();
    }

    private static boolean readsBack(double a, int digits) {
        return new BigDecimal(a).round(new java.math.MathContext(digits, RoundingMode.HALF_EVEN)).doubleValue() == a;
    }

    /** Python's {@code round(x, n)} on a Python float: the decimal correctly rounded (half to even on an exact tie). */
    static double round(double x, int n) {
        if (Double.isNaN(x) || Double.isInfinite(x) || x == 0) {
            return x;
        }
        double r = Double.parseDouble(new BigDecimal(x).setScale(n, RoundingMode.HALF_EVEN).toPlainString());
        return r == 0 ? Math.copySign(0.0, x) : r;
    }

    /** {@code round(x, n)} on a numpy float64 ({@code np.round}): multiply, round half to even, divide. */
    static double npRound(double x, int n) {
        double f = Math.pow(10, n);
        return Math.rint(x * f) / f;
    }

    /** Python's {@code round(x)} to an int: half to even. */
    static long roundInt(double x) {
        return (long) Math.rint(x);
    }

    /** Python's float {@code a % b}: the sign of the divisor. */
    static double mod(double a, double b) {
        double m = a % b;
        if (m != 0) {
            if ((b < 0) != (m < 0)) {
                m += b;
            }
        } else {
            m = Math.copySign(0.0, b);
        }
        return m;
    }

    static JsonArray floats(double... v) {
        JsonArray a = new JsonArray();
        for (double x : v) {
            a.add(x);
        }
        return a;
    }

    /** A deep copy, as {@code json.loads(json.dumps(o))} (numbers keep their Python type). */
    static JsonObject copy(JsonObject o) {
        return o.deepCopy();
    }
}
