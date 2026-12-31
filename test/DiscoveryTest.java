import java.util.*;

class DiscoveryTest {
    static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    static void reject(String request) {
        try {
            JavaDiscovery.respond(request);
            throw new AssertionError("Invalid request accepted");
        } catch (IllegalArgumentException expected) {
            // Expected protocol refusal.
        }
    }

    public static void main(String[] args) {
        String request = """
                {"protocol":"lekalo/runtime/v1","request_id":"sha256:%s",
                 "operation":"discovery.inspect","input":{"schema":"lekalo/discovery/v1","files":[
                 {"path":"pom.xml"},{"path":"settings.gradle"},{"path":"settings.gradle.kts"},
                 {"path":"lib/settings.gradle.kts"},{"path":"lib/build.gradle"},{"path":"pom.xml.bak"}]}}
                """.formatted("1".repeat(64));
        var result = JavaDiscovery.object(new JavaDiscovery.Json(JavaDiscovery.respond(request)).parse());
        var data = JavaDiscovery.object(result.get("result"));
        check(((List<?>) data.get("manifests")).size() == 5);
        var workspaces = (List<?>) data.get("workspaces");
        check(workspaces.size() == 2);
        check(JavaDiscovery.object(workspaces.get(0)).get("path").equals("."));
        check(JavaDiscovery.object(workspaces.get(1)).get("path").equals("lib"));
        reject(request + "{}");
        reject(request.replace("sha256:", "wrong:"));
        reject(request.replace("pom.xml", "\\ud800"));
        reject(request.replace("discovery.inspect", "check"));
        reject(request.replace("\"pom.xml\"", "null"));
    }
}
