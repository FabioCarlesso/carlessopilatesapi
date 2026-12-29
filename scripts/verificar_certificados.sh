#!/usr/bin/env bash
# Falha se houver certificado ou chave privada versionados. O .gitignore não basta: `git add -f` passa por cima dele.
set -euo pipefail

cd "$(git rev-parse --show-toplevel)"

encontrados=$(git ls-files -- \
    ':(icase)*.pfx' ':(icase)*.p12' ':(icase)*.jks' ':(icase)*.keystore' ':(icase)*.pem' ':(icase)*.key')

if [ -n "$encontrados" ]; then
    echo "ERRO: certificado ou chave privada versionado:" >&2
    echo "$encontrados" >&2
    echo "Se o arquivo é verdadeiro, revogue-o na certificadora: docs/deploy.md, seção 'Certificado digital'." >&2
    exit 1
fi

echo "Nenhum certificado ou chave privada versionado."
