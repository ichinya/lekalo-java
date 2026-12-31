import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

// Single-file source launcher. The service never opens a project file.
class JavaDiscovery {
    static final int LIMIT = 8 << 20;
    static final String SCHEMA = "lekalo/discovery/v1";
    static final String PROTOCOL = "lekalo/runtime/v1";
    static final List<String> FILES = List.of("pom.xml", "build.gradle", "build.gradle.kts",
            "settings.gradle", "settings.gradle.kts");

    static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid discovery request");
    }

    static Map<?, ?> object(Object value) {
        require(value instanceof Map);
        return (Map<?, ?>) value;
    }

    static Map<String, ?> inspect(Map<?, ?> input) {
        require(SCHEMA.equals(input.get("schema")) && input.get("files") instanceof List);
        var files = (List<?>) input.get("files");
        require(files.size() <= 10000);
        var manifests = new ArrayList<>();
        var workspaces = new ArrayList<>();
        var seen = new HashSet<String>();
        for (Object file : files) {
            var path = (String) object(file).get("path");
            require(path != null);
            int slash = path.lastIndexOf('/');
            String name = path.substring(slash + 1);
            if (!FILES.contains(name)) continue;
            manifests.add(Map.of("path", path, "detail", "java"));
            if (name.equals("settings.gradle") || name.equals("settings.gradle.kts")) {
                String dir = slash < 0 ? "." : path.substring(0, slash);
                if (seen.add(dir)) {
                    workspaces.add(Map.of("path", dir, "ecosystem", "gradle",
                            "members", List.of(), "confidence", "high"));
                }
            }
        }
        return Map.of("schema", SCHEMA, "manifests", manifests, "workspaces", workspaces,
                "gates", List.of(), "hints", List.of(), "managers", List.of(), "modules", List.of(),
                "names", List.of(), "refused", List.of(), "tools", List.of());
    }

    static String respond(String text) {
        var request = object(new Json(text).parse());
        require(request.keySet().equals(Set.of("protocol", "request_id", "operation", "input")));
        String id = (String) request.get("request_id");
        require(PROTOCOL.equals(request.get("protocol")) && id != null && id.matches("sha256:[0-9a-f]{64}"));
        var input = object(request.get("input"));
        var result = switch ((String) request.get("operation")) {
            case "describe" -> Map.of("capabilities", List.of("discovery/v1"), "id", "lekalo-java",
                    "operations", List.of("discovery.describe", "discovery.inspect"),
                    "rules_api", List.of(), "version", "0.1.0");
            case "discovery.describe" -> Map.of("schema", SCHEMA, "files", FILES, "reads", List.of());
            case "discovery.inspect" -> inspect(input);
            default -> throw new IllegalArgumentException();
        };
        return Json.encode(Map.of("protocol", PROTOCOL, "request_id", id, "result", result));
    }

    public static void main(String[] args) {
        try {
            byte[] data = System.in.readNBytes(LIMIT + 1);
            require(data.length <= LIMIT);
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
            byte[] reply = respond(text).getBytes(StandardCharsets.UTF_8);
            require(reply.length <= LIMIT);
            System.out.write(reply);
            System.out.flush();
        } catch (Exception invalid) {
            System.err.println("Invalid discovery request");
            System.exit(1);
        }
    }

    // The JDK source launcher has no JSON dependency. Validate every value,
    // including unused input fields, before dispatching the closed envelope.
    static final class Json {
        static final Pattern NUMBER = Pattern.compile("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[Ee][+-]?[0-9]+)?");
        final String text;
        int pos;

        Json(String text) { this.text = text; }

        void space() {
            while (pos < text.length() && " \t\r\n".indexOf(text.charAt(pos)) >= 0) pos++;
        }

        boolean take(char ch) {
            space();
            if (pos == text.length() || text.charAt(pos) != ch) return false;
            pos++;
            return true;
        }

        Object parse() {
            var value = value(0);
            space();
            require(pos == text.length());
            return value;
        }

        Object value(int depth) {
            if (take('{')) {
                require(depth < 127);
                var fields = new HashMap<String, Object>();
                if (!take('}')) {
                    do {
                        String key = string();
                        require(take(':') && (depth != 0 || !fields.containsKey(key)));
                        fields.put(key, value(depth + 1));
                    } while (take(','));
                    require(take('}'));
                }
                return fields;
            }
            if (take('[')) {
                require(depth < 127);
                var list = new ArrayList<>();
                if (!take(']')) {
                    do { list.add(value(depth + 1)); } while (take(','));
                    require(take(']'));
                }
                return list;
            }
            if (text.charAt(pos) == '"') return string();
            for (String literal : List.of("true", "false", "null")) {
                if (text.startsWith(literal, pos)) {
                    pos += literal.length();
                    return null; // No primitive except a string can match a discovery field.
                }
            }
            var number = NUMBER.matcher(text).region(pos, text.length());
            require(number.lookingAt() && Double.isFinite(Double.parseDouble(number.group())));
            pos = number.end();
            return null;
        }

        String string() {
            require(take('"'));
            var result = new StringBuilder();
            while (true) {
                char ch = text.charAt(pos++);
                if (ch == '"') break;
                require(ch >= ' ');
                if (ch == '\\') {
                    char escape = text.charAt(pos++);
                    if (escape == 'u') {
                        String hex = text.substring(pos, pos + 4);
                        require(hex.matches("[0-9a-fA-F]{4}"));
                        ch = (char) Integer.parseInt(hex, 16);
                        pos += 4;
                    } else {
                        int index = "\"\\/bfnrt".indexOf(escape);
                        require(index >= 0);
                        ch = "\"\\/\b\f\n\r\t".charAt(index);
                    }
                }
                result.append(ch);
            }
            require(result.codePoints().noneMatch(c -> c >= 0xd800 && c <= 0xdfff));
            return result.toString();
        }

        static String encode(Object value) {
            if (value instanceof Map<?, ?> map) {
                var out = new StringJoiner(",", "{", "}");
                new TreeMap<>(map).forEach((key, item) -> out.add(encode(key) + ":" + encode(item)));
                return out.toString();
            }
            if (value instanceof List<?> list) {
                var out = new StringJoiner(",", "[", "]");
                list.forEach(item -> out.add(encode(item)));
                return out.toString();
            }
            var out = new StringBuilder("\"");
            for (char c : ((String) value).toCharArray()) {
                int index = "\"\\\b\f\n\r\t".indexOf(c);
                if (index >= 0) out.append('\\').append("\"\\bfnrt".charAt(index));
                else if (c < ' ') out.append(String.format("\\u%04x", (int) c));
                else out.append(c);
            }
            return out.append('"').toString();
        }
    }
}
