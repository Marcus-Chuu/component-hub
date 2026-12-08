package com.company.componenthub.ai.application;

import java.io.IOException;
import java.util.regex.Pattern;

/** Stable Node/npm version constraints commonly used by engines, packageManager and version files. */
final class PreviewNodeRange {
    private static final Pattern VERSION = Pattern.compile("v?(\\d+|[xX*])(?:\\.(\\d+|[xX*]))?(?:\\.(\\d+|[xX*]))?");

    static boolean matches(String version, String range) throws IOException {
        if (range == null || range.isBlank() || range.equals("*")) return true;
        int[] actual = parse(version);
        boolean matched = false;
        for (String alternative : range.trim().split("\\s*\\|\\|\\s*", -1)) {
            if (alternative.isBlank()) throw new IOException("空版本范围：" + range);
            var hyphen = Pattern.compile("^(.+?)\\s+-\\s+(.+)$").matcher(alternative);
            boolean satisfies;
            if (hyphen.matches()) {
                int[] lower = parse(hyphen.group(1));
                int[] upper = parse(hyphen.group(2));
                satisfies = compare(actual, floor(lower)) >= 0
                        && (partial(upper) ? compare(actual, ceiling(upper)) < 0 : compare(actual, upper) <= 0);
            } else {
                satisfies = true;
                String normalized = alternative.replaceAll("([<>=~^]+)\\s+", "$1");
                for (String token : normalized.split("\\s+")) {
                    satisfies &= comparator(actual, token);
                }
            }
            matched |= satisfies;
        }
        return matched;
    }

    private static boolean comparator(int[] actual, String token) throws IOException {
        var matcher = Pattern.compile("^(>=|<=|>|<|=|~|\\^)?(.+)$").matcher(token);
        if (!matcher.matches()) throw new IOException("不支持的版本范围：" + token);
        String operator = matcher.group(1) == null ? "=" : matcher.group(1);
        int[] declared = parse(matcher.group(2));
        if (declared[0] < 0 && java.util.Set.of("=", "~", "^").contains(operator)) return true;
        int[] lower = floor(declared);
        int comparison = compare(actual, lower);
        return switch (operator) {
            case ">=" -> comparison >= 0;
            case ">" -> partial(declared) ? compare(actual, ceiling(declared)) >= 0 : comparison > 0;
            case "<" -> comparison < 0;
            case "<=" -> partial(declared) ? compare(actual, ceiling(declared)) < 0 : comparison <= 0;
            case "~" -> comparison >= 0 && compare(actual,
                    declared[1] < 0 ? new int[]{lower[0] + 1, 0, 0} : new int[]{lower[0], lower[1] + 1, 0}) < 0;
            case "^" -> {
                int index = lower[0] > 0 || declared[1] < 0 ? 0 : lower[1] > 0 || declared[2] < 0 ? 1 : 2;
                int[] upper = lower.clone();
                upper[index]++;
                for (int i = index + 1; i < 3; i++) upper[i] = 0;
                yield comparison >= 0 && compare(actual, upper) < 0;
            }
            default -> comparison >= 0 && (partial(declared) ? compare(actual, ceiling(declared)) < 0 : comparison == 0);
        };
    }

    private static int[] parse(String value) throws IOException {
        var matcher = VERSION.matcher(value.trim());
        if (!matcher.matches()) throw new IOException("无法安全解释版本声明：" + value);
        int[] result = {-1, -1, -1};
        try {
            for (int i = 0; i < 3; i++) {
                String part = matcher.group(i + 1);
                if (part == null || part.matches("[xX*]")) break;
                result[i] = Integer.parseInt(part);
            }
        } catch (NumberFormatException exception) { throw new IOException("版本数字过大", exception); }
        return result;
    }

    private static int[] floor(int[] version) {
        return new int[]{Math.max(0, version[0]), Math.max(0, version[1]), Math.max(0, version[2])};
    }
    private static boolean partial(int[] version) { return version[2] < 0; }
    private static int[] ceiling(int[] version) {
        if (version[0] < 0) return new int[]{Integer.MAX_VALUE, 0, 0};
        return version[1] < 0 ? new int[]{version[0] + 1, 0, 0} : new int[]{version[0], version[1] + 1, 0};
    }
    private static int compare(int[] left, int[] right) {
        for (int i = 0; i < 3; i++) {
            int comparison = Integer.compare(left[i], right[i]);
            if (comparison != 0) return comparison;
        }
        return 0;
    }
}
