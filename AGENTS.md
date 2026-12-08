# Repository Guidelines

## Project Structure & Module Organization

The oktoflow platform lives under `platform/`. Java components are grouped by responsibility in directories such as `connectors/`, `transport/`, `services/`, `support/`, and `configuration/`. Within Maven modules, use `src/main/java` and `src/main/resources` for production code and resources, and `src/test/java` and `src/test/resources` for tests and fixtures. Shared test infrastructure lives in `platform/tests/`. The Angular management UI keeps code in `platform/managementUI/src/app/` and assets in `src/assets/` within that module. See `platform/examples/` for sample applications and `platform/documentation/` for developer documentation.

When adding, removing, moving, or renaming a project, update the project lists in the parent and grandparent `README.md` files as applicable. List each project in its containing directory’s README and link directly to the project’s own `README.md`. The higher-level README should link to the relevant project or group README.

## Build, Test, and Development Commands

- Keep the [documented build sequence](platform/documentation/RELEASE.md), the [root Maven reactor POM](pom.xml), and the [Maven Central deployment script](platform/tools/MvnCentral/deployCentral.sh) current and synchronized. Review all three in the same change whenever module membership, dependency order, or published artifacts change. Update each affected file and account for intentional build and publication exclusions.
- Run Maven 3.9.16 with JDK 21. Maven 3.9.7 also works and is the version pinned in the development container. Confirm the Maven and JDK versions with `mvn -version`. See the [build notes](README.md) and [development container configuration](platform/tools/Install/container/DevContainer/Dockerfile).
- The [platform parent POM](platform/platformDependencies/pom.xml) sets `maven.compiler.source` and `maven.compiler.target` to `17`. Keep Java source and bytecode at the Java 17 level for modules that inherit these settings.
- Run `mvn -f platform/support/support/pom.xml test` from the repository root to test that module. Substitute the POM for the component you changed.
- Run `mvn install` from a Maven module to build it, run its configured tests, and install its artifacts into the local Maven repository.
- From `platform/managementUI/`, run `npm install` to install dependencies, `npm start` to serve the UI locally, and `npm run build` to build it. Follow the module README for backend setup.

## CI investigations

- Module `build-jk.xml` files such as the OPC UA connector wrapper import `${user.home}/macros.xml` on the Jenkins agent. The shared `macros.xml` and `global-build.properties` come from [SSEHUB/EASyProducer’s EASyBuildProperties directory](https://github.com/SSEHUB/EASyProducer/tree/master/EASyBuildProperties).
- The shared `mvnPlain` macro sets `inCI=true` and `jacoco.skip=false` on the Maven JVM. Check the module wrapper for Maven command-line arguments that override the shared settings. See [macros.xml](https://github.com/SSEHUB/EASyProducer/blob/master/EASyBuildProperties/macros.xml).
- Read-only access to the SSE Jenkins jobs and build logs is approved for CI investigations. Use the job’s `consoleText` log to check the Maven steps and post-build publisher output. See the [SSE Jenkins IIP-Ecosphere view](https://jenkins-2.sse.uni-hildesheim.de/view/IIP-Ecosphere/).
- `TestWithPlugin` deliberately loads already-built plugins from sibling modules in a full workspace to avoid rebuilding them through Maven. This can hide a missing test dependency in the module POM. Sparse Jenkins checkouts may lack those sibling build outputs and rely on Maven to resolve the declared test dependencies. To reproduce a plugin-loading failure locally, run the module tests without the sibling build outputs. See [TestWithPlugin.java](platform/support/support/src/test/java/test/de/iip_ecosphere/platform/support/TestWithPlugin.java).

## Coding Style & Naming Conventions

Follow the architectural decisions and constraints in Section 4 of the [Platform Handbook](platform/documentation/PlatformHandbook.pdf). Use four spaces for Java indentation and a 120-character line limit. Import `platform/platformDependencies/iipCodeFormatter.xml` into Eclipse and apply the [Checkstyle rules](platform/platformDependencies/iipCodeConventions.xml). Fix Checkstyle errors before committing. Copy the license header from a neighboring Java file. Write Javadoc for classes, interfaces, constructors, and methods at every visibility, including private declarations. When Codex modifies a Java class, add `@author ChatGPT codex` to its class Javadoc and keep existing author tags. Use `de.oktoflow.platform` for new production packages and follow adjacent package names in existing modules. In the UI, use two-space indentation and single quotes in TypeScript.

Follow Handbook rule C11 in Java production and test code. Use `IOException` for I/O failures, `ExecutionException` for execution failures, and `IllegalArgumentException` for invalid arguments. When an API declares a broad `Exception`, catch it at the call site and translate it to the appropriate type, preserving the original cause. Let existing exceptions of the appropriate type propagate directly.

Follow Handbook rule C20 when adding test code. Avoid new split packages across source sets and modules. Use the `test` package prefix for test classes. If tests need a public hook in production code, end the method’s introductory Javadoc description with `[testing]`.

## Testing Guidelines

Name JUnit tests `*Test.java` and follow the module’s `AllTests.java` suite where present. Use ephemeral ports for network tests. Keep Angular Jasmine specs alongside their code as `*.spec.ts` and run them with `npm test` through Karma. Run `mvn install` in the UI module to provision the backend for the full suite.

## UI testing

 Google Chrome is installed and supports graphical UI testing. 
 A permanent Xvfb display is available at DISPLAY=:99.
 Use the executable specified by CHROME_BIN.
 CHROME_BIN points to a container-specific Chrome wrapper
 that disables the Chrome sandbox and first-run dialogs.
 Regular Chrome can be used without headless mode.
 D-Bus warnings during Chrome startup are expected.
 Do not start an additional Xvfb instance.

## Commit & Pull Request Guidelines

Recent commits use short, plain-language subjects. Name the affected component or behavior. In pull requests, summarize the change and verification, link related issues when available, and include screenshots for visible UI changes.
