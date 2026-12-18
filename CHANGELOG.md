# CHANGELOG

All notable changes to this project will be documented in this file.

2.0.3
---
* Build: the plugin is now compiled for Java 17 (was 11), the minimum Java of the supported SonarQube versions and scanners. Building requires JDK 21 or later. CI uses Temurin 21.
* Build: dependency updates. Bundled: gson 2.15.0, commons-io 2.22.0, swagger-parser 2.1.49, sonar-xml-parsing 2.30 (last release for Java 17). Tooling: mockito 5.25, checkstyle 14.5, PMD 7.30, JaCoCo 0.8.16, dependency-check 13.1, sonar-packaging 2.1.1, Maven plugins. GitHub Actions on their latest major versions.
* Build: Maven Enforcer fails the build if a bundled dependency needs a Java version newer than 17.
* Build: removed the `native2ascii-maven-plugin` (no input files; Java 9+ reads UTF-8 resource bundles natively).
* CI: a push to `main` that is not a new release no longer fails the deploy because the version is already in GitHub Packages (409 Conflict).
* Build: Dependabot targets `develop` and ignores `sonar-plugin-api` (it sets the minimum SonarQube version) and `sonar-xml-parsing` 2.31+ (Java 21).

2.0.2
---
**Compatibility:** requires SonarQube Server 2025.4 LTA / Community Build 25.7 or later (plugin API 13.0). Tested against Community Build 25.7 and 26.12.

* Security: fixed XML External Entity (XXE, CWE-611) and SSRF in the XML parsing of BW6 processes/resources, module descriptor, XSD validation and XPath custom rules. All XML parsers are now created through `XmlSecurity`.
* Security: Find Security Bugs detectors added to the SpotBugs analysis (`mvn verify`); SpotBugs upgraded to 4.10.5.
* Security: OWASP dependency-check runs on every push and pull request (fails on CVSS >= 7); Dependabot enabled for Maven and GitHub Actions. Removed the unused `commons-lang` 2.6; PMD upgraded to 7.29.0.
* Fix (#30): "Dead Process Check For Starter Process" flagged every process; it now only evaluates starter processes.
* Fix (#31): starter processes exported by a library builder (`.libbuilder`) are no longer reported as dead.
* Fix (#33): `NullPointerException` in the BW5 catch checks aborted the analysis when a Catch activity had no `catchAll` configuration.
* Fix (#35): `BWVersionCheck` reported BW 6.10+ and BWCE 2.10+ as not recommended (default pattern only matched a single-digit minor version).
* Fix (#24): BW5 measures (`processes`, `groups`, `activities`, `transitions`) are saved and shown on the project report.
* Fix: Global Variables metric for BW5 projects was never computed (`SaxParser.parseDocument` always failed).
* Fix: subprocess detection in BW6 read `META-INF/module.bwm` relative to the working directory instead of the analysed project.
* Fix: analysing BW6 projects printed `[Fatal Error] :1:1: Content is not allowed in prolog.` (reported by the scanner as ERROR) for every non-XML file probed by `XmlHelper.isXML`.
* Feature (#34): new `onlyStarterProcesses` property on the BW5 catch rules (Catch All / Custom Catch) to evaluate them only on starter processes.
* Build: `sonar-plugin-api` 9.17 -> 13.0 (oldest API still supported by SonarSource); Docker test image on SonarQube 26.12, configurable with `SONARQUBE_IMAGE`.
* Build: the Docker integration test runs in CI against SonarQube 25.7 and 26.12. It checks that the plugin is installed and registers its languages, rules and quality profiles, analyses a BW5 and a BW6 sample, and fails on scanner errors or plugin parse warnings.

2.0.1
---
* Static analysis (SpotBugs, PMD, Checkstyle) enforced in the build.
* Remediated dependency CVEs (jackson 2.18.9, commons-lang3 3.18.0, rhino 1.7.15.1).
* Dockerized end-to-end integration test (`make integration-test`).
* CI fixes for the Maven deploy to GitHub Packages and the coverage report.

2.0.0
---
* Merge of TIBCO BusinessWorks™ 5.x and TIBCO BusinessWorks™ 6.x/TIBCO BusinessWorks™ Container Edition 2.x plugin in a single component
* First open-source version
