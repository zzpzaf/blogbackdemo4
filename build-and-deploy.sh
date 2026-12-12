#!/bin/bash

# 261212
# If the Maven build fails, the script stops before copying an old jar.
set -e

# 261212
# It switches to the script's own folder first, so the script works even when you run it from somewhere else.
cd "$(dirname "$0")"


# 261212
# "/Users/zafeiropoulospanos/.m2/wrapper/dists/apache-maven-3.8.6-bin/1ks0nkde5v1pk9vtc31i9d0lcd/apache-maven-3.8.6/bin/mvn" -DskipTests package -f "/Users/DEV/PROJ/STS4_VSCode_Workspace1/blogbackdemo4/pom.xml"
# cp target/blogbackdemo4*.jar ~/DOCKER_SHARE1/net2/backend/api/
# Uses the project's Maven Wrapper instead of a hard-coded Maven path.
./mvnw -DskipTests package
cp target/blogbackdemo4*.jar ~/DOCKER_SHARE1/net2/backend/api/