# SonarQube image the plugin is installed into (integration tests / local runs).
# Override with: docker build --build-arg SONARQUBE_IMAGE=sonarqube:<tag> docker/
ARG SONARQUBE_IMAGE=sonarqube:26.12.0.136340-community
FROM ${SONARQUBE_IMAGE}
COPY extensions/sonar-bw-plugin-*.jar /opt/sonarqube/extensions/plugins
