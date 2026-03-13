#!/usr/bin/env bash

set -euo pipefail

# Resolve a secret from either:
# 1) <NAME>_FILE (mounted secret file, preferred)
# 2) <NAME> (environment variable)
resolve_secret_value() {
    local name="$1"
    local file_name="${name}_FILE"
    local secret_file="${!file_name:-}"
    local secret_value="${!name:-}"

    if [[ -n "${secret_file}" ]]; then
        if [[ ! -r "${secret_file}" ]]; then
            echo "Secret file for ${name} is not readable: ${secret_file}" >&2
            return 1
        fi
        secret_value="$(tr -d '\r\n' < "${secret_file}")"
    fi

    printf '%s' "${secret_value}"
}

require_secret_reference_doc() {
    local reference_doc="$1"
    if [[ ! -f "${reference_doc}" ]]; then
        echo "Secret reference document is missing: ${reference_doc}" >&2
        return 1
    fi
    return 0
}
