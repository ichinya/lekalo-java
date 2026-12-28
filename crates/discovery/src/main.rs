//! Inspect host-supplied names only. No project file is opened or executed.
use lekalo_runtime_v1::{Error, Runtime};
use serde_json::{json, Value};
use std::collections::BTreeSet;

const SCHEMA: &str = "lekalo/discovery/v1";
const FILES: &[&str] = &[
    "pom.xml",
    "build.gradle",
    "build.gradle.kts",
    "settings.gradle",
    "settings.gradle.kts",
];

fn inspect(input: Value) -> Result<Value, Error> {
    let invalid = || Error::new("discovery-input", "invalid discovery request");
    if input["schema"] != SCHEMA {
        return Err(invalid());
    }
    let files = input["files"]
        .as_array()
        .filter(|v| v.len() <= 10_000)
        .ok_or_else(invalid)?;
    let mut manifests = Vec::new();
    let mut seen = BTreeSet::new();
    let mut workspaces = Vec::new();
    for file in files {
        let path = file["path"].as_str().ok_or_else(invalid)?;
        let name = path.rsplit('/').next().unwrap_or_default();
        if !FILES.contains(&name) {
            continue;
        }
        manifests.push(json!({"path":path, "detail":"java"}));
        if matches!(name, "settings.gradle" | "settings.gradle.kts") {
            let directory = path.rsplit_once('/').map_or(".", |(parent, _)| parent);
            if seen.insert(directory) {
                workspaces.push(
                    json!({"path":directory,"ecosystem":"gradle","members":[],"confidence":"high"}),
                );
            }
        }
    }
    Ok(json!({
        "schema":SCHEMA, "manifests":manifests, "managers":[], "hints":[],
        "workspaces":workspaces, "tools":[], "gates":[], "modules":[], "names":[], "refused":[]
    }))
}

fn service() -> Runtime {
    Runtime::new("lekalo-java", env!("CARGO_PKG_VERSION"))
        .capabilities(["discovery/v1"])
        .operation("discovery.describe", |_| {
            Ok(json!({"schema":SCHEMA, "files":FILES, "reads":[]}))
        })
        .operation("discovery.inspect", inspect)
}

fn main() -> Result<(), Error> {
    service().serve().map(|_| ())
}

#[cfg(test)]
mod tests {
    use super::*;
    use lekalo_runtime_v1::{Request, PROTOCOL};

    #[test]
    fn matches_only_complete_file_names_and_keeps_source_order() {
        let paths = [
            "pom.xml",
            "m/build.gradle",
            "m/build.gradle.kts",
            "settings.gradle",
            "m/settings.gradle",
            "m/settings.gradle.kts",
        ];
        let files = paths
            .into_iter()
            .chain(["m/build.gradle.bak", "Gemfile", "settings.xml"])
            .map(|path| json!({"path":path}))
            .collect::<Vec<_>>();
        let found = inspect(json!({"schema":SCHEMA, "files":files, "reads":[]})).unwrap();
        let wanted = paths.map(|path| json!({"path":path,"detail":"java"}));
        assert_eq!(found["manifests"], json!(wanted));
        assert_eq!(
            found["workspaces"],
            json!([
                {"path":".","ecosystem":"gradle","members":[],"confidence":"high"},
                {"path":"m","ecosystem":"gradle","members":[],"confidence":"high"}
            ])
        );
        assert_eq!(found["hints"], json!([]));
        let files = json!([{"path":"m/pom.xml"}, {"path":"m/build.gradle"}]);
        let plain = inspect(json!({"schema":SCHEMA,"files":files,"reads":[]})).unwrap();
        assert_eq!(plain["workspaces"], json!([]));
    }

    #[test]
    fn bounds_the_request_and_refuses_malformed_input() {
        for input in [
            json!({}),
            json!({"schema":"unknown","files":[]}),
            json!({"schema":SCHEMA,"files":[{"path":null}]}),
            json!({"schema":SCHEMA,"files":vec![json!({"path":"x"});10_001]}),
        ] {
            assert!(inspect(input).is_err());
        }
        let request = Request {
            protocol: PROTOCOL.to_owned(),
            request_id: "sha256:bad".into(),
            operation: "discovery.describe".into(),
            input: json!({}),
        };
        assert!(service().handle_request(request).is_err());
    }
}
