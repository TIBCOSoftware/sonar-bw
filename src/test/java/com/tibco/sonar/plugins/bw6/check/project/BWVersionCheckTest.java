package com.tibco.sonar.plugins.bw6.check.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tibco.sonar.plugins.bw6.source.ProjectSource;
import com.tibco.utils.bw6.model.Project;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import org.junit.Test;
import org.sonar.check.RuleProperty;

public class BWVersionCheckTest {

    private static final String[] ACCEPTED = {"6.5.0", "6.9.1", "6.10.0", "6.12.0", "2.5.1", "2.10.0", "6.5"};
    private static final String[] REJECTED = {"6.4.3", "6.1.0", "6.x", "2.4.0", "5.14.0", "7.0.0", "66.5.0", "6.05.0"};

    @Test
    public void defaultPatternAcceptsSupportedVersions() {
        for (String version : ACCEPTED) {
            assertTrue(version, version.matches(BWVersionCheck.DEFAULT_PATTERN));
        }
    }

    @Test
    public void defaultPatternRejectsOldOrUnknownVersions() {
        for (String version : REJECTED) {
            assertFalse(version, version.matches(BWVersionCheck.DEFAULT_PATTERN));
        }
    }

    @Test
    public void rulePropertyUsesDefaultPattern() throws NoSuchFieldException {
        RuleProperty property = BWVersionCheck.class.getDeclaredField("baselineBWversionpattern")
                .getAnnotation(RuleProperty.class);
        assertEquals(BWVersionCheck.DEFAULT_PATTERN, property.defaultValue());
    }

    @Test
    public void twoDigitMinorVersionFromManifestIsNotReported() {
        BWVersionCheck check = checkFor("6.12.0 V12 2024-06-12");
        verify(check, never()).reportIssueOnFile(anyString());
    }

    @Test
    public void oldVersionFromManifestIsReported() {
        BWVersionCheck check = checkFor("6.4.3 V30 2019-01-01");
        verify(check, times(1)).reportIssueOnFile(anyString());
    }

    private static BWVersionCheck checkFor(String bwVersion) {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().putValue("TIBCO-BW-Version", bwVersion);
        Project project = mock(Project.class);
        when(project.getManifest()).thenReturn(manifest);
        ProjectSource source = mock(ProjectSource.class);
        when(source.getProject()).thenReturn(project);

        BWVersionCheck check = spy(new BWVersionCheck());
        check.baselineBWversionpattern = BWVersionCheck.DEFAULT_PATTERN;
        doNothing().when(check).reportIssueOnFile(anyString());
        check.validate(source);
        return check;
    }
}
