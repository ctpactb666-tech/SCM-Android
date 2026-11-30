#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT HUP INT TERM
kotlinc app/src/main/java/com/scm/party/NavigationPolicy.kt app/src/main/java/com/scm/party/StaffAccess.kt app/src/main/java/com/scm/party/ListPolicy.kt checks/NavigationPolicyCheck.kt checks/StaffAccessCheck.kt app/src/main/java/com/scm/party/ConnectionPolicy.kt checks/ListPolicyCheck.kt checks/ConnectionPolicyCheck.kt app/src/main/java/com/scm/party/RolePresentation.kt checks/RolePresentationCheck.kt app/src/main/java/com/scm/party/LayoutPolicy.kt checks/LayoutPolicyCheck.kt -include-runtime -d "$work/check.jar"
java -jar "$work/check.jar"
