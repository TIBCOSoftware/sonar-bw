/*
* Copyright © 2023 - 2024. Cloud Software Group, Inc.
* This file is subject to the license terms contained
* in the license file that is distributed with this file.
*/
package com.tibco.sonar.plugins.bw6.check.project;

import com.tibco.sonar.plugins.bw6.check.AbstractProjectCheck;
import com.tibco.sonar.plugins.bw6.profile.BWProcessQualityProfile;
import com.tibco.sonar.plugins.bw6.source.ProjectSource;
import com.tibco.utils.bw6.model.Project;
import com.tibco.utils.bw6.model.XsdResource;
import com.tibco.utils.common.XmlSecurity;
import java.io.File;
import java.io.InputStream;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.SchemaFactory;
import org.sonar.api.batch.fs.InputFile;

import com.tibco.utils.common.logger.Logger;
import com.tibco.utils.common.logger.LoggerFactory;
import org.sonar.check.BelongsToProfile;
import org.sonar.check.Priority;
import org.sonar.check.Rule;

@Rule(
        key = XSDValidationCheck.RULE_KEY,
        name = "XSD Validation Check",
        description = "Check in the XSD inside the project are valid or have some errors",
        priority = Priority.MINOR )

@BelongsToProfile(title = BWProcessQualityProfile.PROFILE_NAME, priority = Priority.MINOR)
public class XSDValidationCheck extends AbstractProjectCheck {

    public static final String RULE_KEY = "XSDValidation";

    private static final Logger LOG = LoggerFactory.getLogger(XSDValidationCheck.class);

    @Override
    public void validate(ProjectSource resourceXml) {
        LOG.debug("Started rule: " + this.getClass());
        Project project = resourceXml.getProject();
        LOG.debug("Checking project files");

        if (project != null) {
            for (XsdResource schema : project.getSchemas()) {
                InputFile schemaFile = resourceXml.getMap().getFile(schema);
                if(schemaFile != null){
                    String errorList = loadSchema(schemaFile, project.getFile());
                    if(errorList != null){
                         reportIssueOnFile("Detected errors on Schema [" + schemaFile.filename() + "] with message: [" + errorList + "]",schemaFile,1);
                    }
                }                
            }
        }

    }

    /**
     * Compiles the schema with a hardened {@link SchemaFactory}: DTDs are never loaded and imported schemas are only
     * resolved from files inside {@code projectDir}.
     *
     * @return the validation error, or {@code null} when the schema is valid.
     */
    public static String loadSchema(InputFile file, File projectDir) {
        try (InputStream in = file.inputStream()) {
            SchemaFactory factory = XmlSecurity.newSchemaFactory(projectDir);
            factory.newSchema(new StreamSource(in, file.uri().toString()));
        } catch (Exception e) {
            return e.toString();
        }
        return null;
    }

    @Override
    public String getRuleKeyName() {
        return RULE_KEY;
    }

    @Override
    public Logger getLogger() {
        return LOG;
    }

}
