{
  description = "MCP TLA+ Server";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";
    flake-utils.url = "github:numtide/flake-utils";
  };

  outputs = { self, nixpkgs, flake-utils }:
    flake-utils.lib.eachDefaultSystem (system:
      let
        pkgs = import nixpkgs { inherit system; };
        jdk = pkgs.jdk21;
        gradle = pkgs.gradle.override { java = jdk; };
        tla2tools = pkgs.fetchurl {
          url = "https://github.com/tlaplus/tlaplus/releases/download/v1.7.4/tla2tools.jar";
          sha256 = "sha256-k2omIGHJFGlN/WaaVDviRXPEXVqg/yCouWsj0B4FDog=";
        };
      in {
        devShells.default = pkgs.mkShell {
          buildInputs = [ jdk gradle ];
          shellHook = ''
            export JAVA_HOME="${jdk.home}"
            export TLA2TOOLS_JAR="${tla2tools}"
            echo "MCP TLA+ dev: JDK 21 + Gradle + tla2tools.jar"
          '';
        };
        packages.tla2tools = tla2tools;
      }
    );
}
