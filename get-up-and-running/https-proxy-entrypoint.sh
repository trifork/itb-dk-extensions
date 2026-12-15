#!/bin/sh
# Starts Caddy for the HTTPS overlay. The "ITB uploads" page (/xds-uploads/) is behind HTTP basic
# authentication with the ITB admin user: start.sh passes ITB_UPLOADS_USER/ITB_UPLOADS_PASSWORD
# (read from the ignored .itb-users.env), the password is hashed here with Caddy's bcrypt, and only
# the hash is written, to a snippet the Caddyfile imports on every load and reload. Without a
# usable sign-in the page stays closed behind a random password nobody knows.
set -eu

AUTH=/tmp/uploads-auth.caddy
user=${ITB_UPLOADS_USER:-}
password=${ITB_UPLOADS_PASSWORD:-}

# The user name goes into the Caddyfile, so only plain characters are accepted.
case $user in
    '' | *[!A-Za-z0-9@._+-]*) user='' ;;
esac
if [ -z "$user" ] || [ -z "$password" ]; then
    echo 'ITB uploads page: no usable admin sign-in was provided, so it stays closed.' >&2
    user=uploads-disabled
    password=$(head -c 32 /dev/urandom | base64)
fi

hash=$(caddy hash-password --plaintext="$password")
umask 077
printf 'basic_auth {\n\t%s %s\n}\n' "$user" "$hash" > "$AUTH"
unset password ITB_UPLOADS_PASSWORD

exec caddy run --config /etc/caddy/Caddyfile --adapter caddyfile
