#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DESKTOP_DIR="${ROOT_DIR}/desktop"
BUILD_DIR="${DESKTOP_DIR}/build"
CLASSES_DIR="${BUILD_DIR}/classes"

rm -rf "${BUILD_DIR}"
mkdir -p "${CLASSES_DIR}" "${ROOT_DIR}/releases/linux" "${ROOT_DIR}/releases/windows"

javac --release 17 -d "${CLASSES_DIR}" \
  "${DESKTOP_DIR}/src/io/github/hackoilll000/trbflow/desktop/TrbFlowDesktopApp.java"

cat > "${BUILD_DIR}/MANIFEST.MF" <<'EOF'
Manifest-Version: 1.0
Main-Class: io.github.hackoilll000.trbflow.desktop.TrbFlowDesktopApp
Implementation-Title: TRB Flow Desktop
Implementation-Version: 2.0.0
EOF

jar cfm "${BUILD_DIR}/trb-flow-desktop-v2.0.0.jar" "${BUILD_DIR}/MANIFEST.MF" -C "${CLASSES_DIR}" .

# Package Linux x64 tar.gz bundle
LINUX_STAGE="${BUILD_DIR}/stage-linux/trb-flow-v2.0.0-linux-x64"
mkdir -p "${LINUX_STAGE}"
cp "${BUILD_DIR}/trb-flow-desktop-v2.0.0.jar" "${LINUX_STAGE}/"
cp "${DESKTOP_DIR}/scripts/trb-flow.sh" "${LINUX_STAGE}/"
cp "${DESKTOP_DIR}/scripts/trb-flow.desktop" "${LINUX_STAGE}/"
cp "${DESKTOP_DIR}/README.md" "${LINUX_STAGE}/README.md"
chmod +x "${LINUX_STAGE}/trb-flow.sh"
tar -C "${BUILD_DIR}/stage-linux" -czf "${ROOT_DIR}/releases/linux/TRB-Flow-v2.0.0-linux-x64.tar.gz" "trb-flow-v2.0.0-linux-x64"

# Package Windows x64 portable zip bundle
WIN_STAGE="${BUILD_DIR}/stage-windows/TRB-Flow-v2.0.0-windows-x64"
mkdir -p "${WIN_STAGE}"
cp "${BUILD_DIR}/trb-flow-desktop-v2.0.0.jar" "${WIN_STAGE}/"
cp "${DESKTOP_DIR}/scripts/TRB-Flow.bat" "${WIN_STAGE}/"
cp "${DESKTOP_DIR}/README.md" "${WIN_STAGE}/README.md"
(cd "${BUILD_DIR}/stage-windows" && zip -qr "${ROOT_DIR}/releases/windows/TRB-Flow-v2.0.0-windows-x64.zip" "TRB-Flow-v2.0.0-windows-x64")

echo "Built Desktop JAR + Linux/Windows bundles successfully."
