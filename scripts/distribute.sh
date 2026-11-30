#!/usr/bin/env zsh
set -euo pipefail

# Script de build e assinatura Release do FinSense Android
# Uso:
#   zsh scripts/distribute.sh              # Gera APK release e assina em dist/FinSense-release.apk
#   zsh scripts/distribute.sh --with-tests # Executa unit tests antes do build release
#   zsh scripts/distribute.sh --install    # Instala via adb no dispositivo conectado após assinar

SCRIPT_DIR="${0:A:h}"
PROJECT_ROOT="${SCRIPT_DIR:h}"
cd "$PROJECT_ROOT"

WITH_TESTS=false
INSTALL_ADB=false
for arg in "$@"; do
  case "$arg" in
    --with-tests) WITH_TESTS=true ;;
    --install)    INSTALL_ADB=true ;;
    --help|-h)
      cat <<'EOF'
Uso: zsh scripts/distribute.sh [opções]

Opções:
  --with-tests   Executa ./gradlew testDebugUnitTest antes de gerar o APK release
  --install      Instala o APK assinado via adb install -r após a assinatura
  -h, --help     Exibe esta ajuda

Variáveis de ambiente opcionais:
  KEYSTORE_PATH  Caminho da keystore (padrão: ~/finsense-release.jks)
  KEYSTORE_ALIAS Alias na keystore (se houver apenas 1, detectado/usado automaticamente)
  KEYSTORE_PASS  Senha da keystore (se omitida, apksigner solicita interativamente)
  KEY_PASS       Senha da chave (se diferente da keystore)
EOF
      exit 0
      ;;
    *)
      echo "Opção desconhecida: $arg (use --help para ver opções)" >&2
      exit 1
      ;;
  esac
done

# 1. Localizar JAVA_HOME (Java 21+)
if [[ -z "${JAVA_HOME:-}" || ! -x "${JAVA_HOME}/bin/java" ]]; then
  if [[ -x "/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home/bin/java" ]]; then
    export JAVA_HOME="/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home"
  elif command -v /usr/libexec/java_home >/dev/null 2>&1; then
    export JAVA_HOME="$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home)"
  fi
fi

if [[ -z "${JAVA_HOME:-}" || ! -x "${JAVA_HOME}/bin/java" ]]; then
  echo "Erro: JDK 21 não encontrado. Defina JAVA_HOME." >&2
  exit 1
fi

# 2. Localizar ANDROID_HOME e build-tools
if [[ -z "${ANDROID_HOME:-}" || ! -d "${ANDROID_HOME}" ]]; then
  if [[ -d "/opt/homebrew/share/android-commandlinetools" ]]; then
    export ANDROID_HOME="/opt/homebrew/share/android-commandlinetools"
  elif [[ -d "$HOME/Library/Android/sdk" ]]; then
    export ANDROID_HOME="$HOME/Library/Android/sdk"
  fi
fi

if [[ -z "${ANDROID_HOME:-}" || ! -d "${ANDROID_HOME}" ]]; then
  echo "Erro: Android SDK não encontrado. Defina ANDROID_HOME." >&2
  exit 1
fi

export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"

APKSIGNER="$(ls -1d "$ANDROID_HOME"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -n 1 || true)"
ZIPALIGN="$(ls -1d "$ANDROID_HOME"/build-tools/*/zipalign 2>/dev/null | sort -V | tail -n 1 || true)"

if [[ -z "$APKSIGNER" || ! -x "$APKSIGNER" ]]; then
  echo "Erro: apksigner não encontrado em $ANDROID_HOME/build-tools." >&2
  exit 1
fi

# 3. Validar Keystore
KEYSTORE_PATH="${KEYSTORE_PATH:-$HOME/finsense-release.jks}"
if [[ ! -f "$KEYSTORE_PATH" ]]; then
  cat >&2 <<EOF
Erro: Keystore não encontrada em: $KEYSTORE_PATH

Crie uma uma única vez com:
  "$JAVA_HOME/bin/keytool" -genkey -v -keystore "$KEYSTORE_PATH" -keyalg RSA -keysize 2048 -validity 10000 -alias finsense
EOF
  exit 1
fi

# 4. Opcional: rodar testes unitários
if [[ "$WITH_TESTS" == true ]]; then
  echo "==> Executando testes unitários..."
  ./gradlew testDebugUnitTest --no-daemon
fi

# 5. Compilar APK Release (com R8 e URL de produção)
echo "==> Gerando build Release (assembleRelease)..."
./gradlew assembleRelease --no-daemon

UNSIGNED_APK="app/build/outputs/apk/release/app-release-unsigned.apk"
if [[ ! -f "$UNSIGNED_APK" ]]; then
  echo "Erro: APK não encontrado em $UNSIGNED_APK" >&2
  exit 1
fi

mkdir -p dist
ALIGNED_APK="app/build/outputs/apk/release/app-release-aligned.apk"
RELEASE_SIGNED_APK="app/build/outputs/apk/release/app-release-signed.apk"
DIST_APK="dist/FinSense-release.apk"

# Garante alinhamento 4-byte (caso necessário)
APK_TO_SIGN="$UNSIGNED_APK"
if [[ -n "$ZIPALIGN" && -x "$ZIPALIGN" ]]; then
  if ! "$ZIPALIGN" -c -p 4 "$UNSIGNED_APK" >/dev/null 2>&1; then
    "$ZIPALIGN" -f -p 4 "$UNSIGNED_APK" "$ALIGNED_APK"
    APK_TO_SIGN="$ALIGNED_APK"
  fi
fi

# 6. Assinar APK
echo "==> Assinando APK com keystore: $KEYSTORE_PATH"
SIGN_ARGS=(sign --ks "$KEYSTORE_PATH" --out "$RELEASE_SIGNED_APK")
if [[ -n "${KEYSTORE_ALIAS:-}" ]]; then
  SIGN_ARGS+=(--ks-key-alias "$KEYSTORE_ALIAS")
fi
if [[ -n "${KEYSTORE_PASS:-}" ]]; then
  SIGN_ARGS+=(--ks-pass "env:KEYSTORE_PASS")
fi
if [[ -n "${KEY_PASS:-}" ]]; then
  SIGN_ARGS+=(--key-pass "env:KEY_PASS")
fi
SIGN_ARGS+=("$APK_TO_SIGN")

"$APKSIGNER" "${SIGN_ARGS[@]}"
rm -f "$ALIGNED_APK"

# 7. Verificar assinatura e disponibilizar em dist/
"$APKSIGNER" verify --print-certs "$RELEASE_SIGNED_APK" >/dev/null
cp "$RELEASE_SIGNED_APK" "$DIST_APK"

APK_SIZE="$(du -h "$DIST_APK" | awk '{print $1}')"
echo ""
echo "Build Release assinado com sucesso ($APK_SIZE):"
echo "  - $PROJECT_ROOT/$DIST_APK"
echo "  - $PROJECT_ROOT/$RELEASE_SIGNED_APK"

# 8. Opcional: instalar via ADB
if [[ "$INSTALL_ADB" == true ]]; then
  echo ""
  echo "==> Instalando no dispositivo via ADB..."
  "$ANDROID_HOME/platform-tools/adb" install -r "$DIST_APK"
else
  echo ""
  echo "Para instalar via USB no celular:"
  echo "  $ANDROID_HOME/platform-tools/adb install -r \"$PROJECT_ROOT/$DIST_APK\""
fi
