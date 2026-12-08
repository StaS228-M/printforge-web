#!/bin/sh
set -eu

if [ -z "${DB_URL:-}" ] && [ -n "${RENDER_DATABASE_URL:-}" ]; then
    case "$RENDER_DATABASE_URL" in
        postgresql://*|postgres://*)
            database_location=${RENDER_DATABASE_URL#*://}
            database_location=${database_location##*@}
            export DB_URL="jdbc:postgresql://$database_location"
            ;;
        *)
            printf '%s\n' 'RENDER_DATABASE_URL must use the PostgreSQL URL scheme.' >&2
            exit 1
            ;;
    esac
fi

exec java -jar /app/printforge.jar "$@"
