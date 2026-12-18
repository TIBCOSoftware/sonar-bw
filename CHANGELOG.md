# CHANGELOG

All notable changes to this project will be documented in this file.

2.0.2
---
* Security: fixed XML External Entity (XXE, CWE-611) and SSRF in the XML parsing of BW6 processes/resources, module descriptor, XSD validation and XPath custom rules. All XML parsers are now created through `XmlSecurity`.
* Security: Find Security Bugs detectors added to the SpotBugs analysis (`mvn verify`); SpotBugs upgraded to 4.10.5.
* Fix: Global Variables metric for BW5 projects was never computed (`SaxParser.parseDocument` always failed).
* Fix: subprocess detection in BW6 read `META-INF/module.bwm` relative to the working directory instead of the analysed project.
* Fix: analysing BW6 projects printed `[Fatal Error] :1:1: Content is not allowed in prolog.` (reported by the scanner as ERROR) for every non-XML file probed by `XmlHelper.isXML`.
* Build: the Docker integration test now checks that the plugin is installed and registers its languages, rules and quality profiles, analyses a BW6 sample module as well as the BW5 one, and fails on scanner errors or plugin parse warnings.

2.0.0
---
* Merge of TIBCO BusinessWorks™ 5.x and TIBCO BusinessWorks™ 6.x/TIBCO BusinessWorks™ Container Edition 2.x plugin in a single component
* First open-source version
