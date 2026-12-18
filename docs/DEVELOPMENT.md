# Developing the Plugin

Plugin development requires intermediate-level Java programming skills. In particular it is important to userstand Java List iteration and the Java Streams mechanisms.

## Environment setup

This can be set up on any Java-based IDE that has a maven supports. Popular choices are Eclipse, IDEA or Apache Netbeans, but you can use any other of your preference, here we include the steps for Eclipse usage but just as a reference.

### Eclipse

1. Create a new Eclipse workspace
   <br/>
2. Import the location of the git repository into the workspace

Generally the easiest way to run and test the plugin is to make use of the JUnit tests. Right-click on a test for the feature you are interested in and select "Debug as JUnit test". You can then add breakpoints either in the model parser or in your rule depending upon your requirements.

## Development Use Cases

Any development of the plugin will require an understanding of the TIBCO BW Object Model. However if you are simply adding a new rule then you may find that simply adding a breakpoint once a model has been loaded and then investigating the object model for the condition you are interested in is the easiest way of working.


### Adding/Modifying Rules

This is likely to be the most common change the the plugin. Each rule is implemented as a single Java class that is invoked by the plugin system. To create a new rule:

1. Add a new Java class to "`src/main/java/com/tibco/sonar/plugins/bw6/check`". Typically this is called "`<RuleName>Check.java`". This class can be based on AbstractCheck in order to check conditions in the whole application. Ideally if the rule applies to a process, resource or the whole project then use you should use one of the AbstractProcessCheck, AbstractResourceCheck, AbstractProjectCheck abstract classes instead.
   <br/>
2. Ensure the "`RULE_KEY`" entry of the new class is set to the `<ruleName>`
   <br/>
3. Consider if the rule should be classified by any [tags](https://docs.sonarsource.com/sonarqube/latest/user-guide/rules/built-in-rule-tags) to categorise the type of condition the rule tests for.
   <br/>
4. Add a reference to the new rule to file "`src/main/java/com/tibco/sonar/plugins/bw6/rulerepository/ProcessRuleDefinition.java`". Without this entry the rule will not be available within SonarQube.
   <br/>
5. Create a documentation HTML file in "`src/main/resources/org/sonar/i10n/bw6process/rules/<RuleName>.html`"
   <br/>
6. If necessary add a new application file to "`tests`" that has the new feature you wish to test. Note that one of the existing tests may already be suitable in which case you can skip this step.
   <br/>
7. Add a new JUnit test class to "`src/test/java/com/tibco/sonar/plugins/bw6/check/process`". Typically this is called "`<RuleName>CheckTest.java`". Add test conditions to this test class to fully test your new rule.

### Security checks

The plugin parses source code that may come from untrusted contributors (for example pull requests analysed in CI), so it is built with security checks that break the build:

* **Find Security Bugs** (SpotBugs plugin), part of the SpotBugs analysis bound to `mvn verify` (run by the `build` job in CI). It adds the security detectors: XXE, injection (command, SQL, LDAP, XPath), path traversal, SSRF, unsafe deserialization, weak cryptography, etc. Run it alone with `mvn compile spotbugs:check`. Reviewed, non-exploitable findings are accepted in `spotbugs-exclude.xml`, matched as narrowly as possible and with a justification.
* **XML parsers**: never call `DocumentBuilderFactory`, `SAXParserFactory`, `SchemaFactory`, `TransformerFactory`, `XMLInputFactory` or `XPathFactory` directly. Use the hardened factories in `com.tibco.utils.common.XmlSecurity` (DOCTYPE disallowed, no external entities, DTDs or schemas outside the project). `XmlParserFactoryGuardTest` fails the build otherwise, and `XmlSecurityTest` holds the XXE/SSRF regression tests.

### Testing

Testing should be done initially by running the JUnit tests. However the plugin should also be tested in a SonarQube server instance.

#### Automated integration test

`make it` builds the plugin, bakes it into a SonarQube image (`docker/Dockerfile`) and runs `docker/integration-test.sh`, which:

* checks the server starts and `/api/plugins/installed` lists `BWPlugin`, with the `bw5`/`bw6` languages, rules and a default quality profile with active rules;
* scans the BW5 sample (`src/test/resources/bw/bw5/SonarSamples`) and the BW6 sample module (`src/test/resources/bw/bw6/SonarSample`) with the dockerised `sonar-scanner`, and checks each produces files and issues from the plugin's own rules (and, for BW5, the `processes` measure);
* fails on `ERROR` lines in the scanner output, on plugin parse warnings (`Unable to analyse`, `Error parsing`…) and on plugin-related errors in the server `web.log`/`ce.log`.

The CI runs it on every push and pull request against the oldest and newest supported SonarQube versions (`integration-test` job), and `deploy` depends on it. Use `SONARQUBE_IMAGE=sonarqube:<tag> make it` to try another version and `KEEP_RUNNING=1` to keep the server up afterwards.

#### Manual testing

The easiest approach is via Docker Compose:

1. Download and unzip the [sonarqube scanner](https://docs.sonarsource.com/sonarqube-server/latest/analyzing-source-code/scanners/sonarscanner/)
   </br>

2. Package the plugin code and generate a Docker image to test it locally by running the `make ` command:

   ```shell
   make
   ```

3. Start a docker instance with the plugin installed

   ```shell
   make docker-run
   ```

4. Log into [SonarQube](http://localhost:9000) and change the admin password
   </br>
5. Generate an access token

   - Click `Administration/Security/Users`
   - Click on "`Tokens`" icon for `Administrator` user
   - Click "`Update Tokens`"
   - Enter a name, set expiry as required and then generate a token
   - Copy the new token
     <br/>

6Run the analysis

   ```shell
   ~/sonar-scanner/bin/sonar-scanner -Dsonar.login="<token>"
   ```

## Development Notes



---

[< Return to BUILDING file](./BUILDING.md) | [<< Return to main README file](../README.md)
