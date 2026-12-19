#!/usr/bin/env bash
# Runs on the EC2 host as root, started by GitHub Actions through SSM Run Command.
# Usage: deploy.sh <ecr-image-uri-with-sha-tag>
#
# 1. Pulls the new image.
# 2. Rebuilds /opt/nova/.env from SSM Parameter Store (values are never printed).
# 3. Starts the stack. The server runs its SQL migrations before it listens, so a
#    healthy /health means the schema is current.
# 4. On the first deploy against an empty database (and only then), loads GeoNames place lists.
#    Later deploys skip this, so admin edits are never touched.
# 5. If /health does not pass within ~2 minutes, rolls back to the previous image.
set -euo pipefail

IMAGE="${1:?usage: deploy.sh <image-uri>}"
cd /opt/nova
# shellcheck disable=SC1091
source ./nova.env   # AWS_REGION, PARAM_PATH (written at instance boot)

# Only this account's region and repository are accepted.
if [[ "$IMAGE" != *".dkr.ecr.${AWS_REGION}.amazonaws.com/nova-server:"* ]]; then
  echo "refusing image outside ECR nova-server in ${AWS_REGION}: $IMAGE" >&2
  exit 2
fi

echo "pulling $IMAGE"
aws ecr get-login-password --region "$AWS_REGION" \
  | docker login --username AWS --password-stdin "${IMAGE%%/*}" >/dev/null
docker pull "$IMAGE" >/dev/null

# Secrets: every parameter under PARAM_PATH becomes KEY=value. Single-line values only.
umask 077
env_json=$(aws ssm get-parameters-by-path \
  --region "$AWS_REGION" --path "$PARAM_PATH" --recursive --with-decryption \
  --output json)
# A multi-line value (e.g. a service-account JSON file) is not valid in a .env file and would
# make every later deploy fail at `docker compose`. Fail here instead, naming the parameter.
if bad=$(jq -r '.Parameters[] | select(.Value | contains("\n")) | .Name' <<<"$env_json") && [[ -n "$bad" ]]; then
  echo "refusing to build .env: these values contain newlines (store them base64-encoded):" >&2
  echo "$bad" >&2
  exit 3
fi
jq -r '.Parameters[] | "\(.Name | split("/") | last)=\(.Value)"' <<<"$env_json" > .env.new
mv .env.new .env
chmod 600 .env

PREV=""
if [ -f current_image ]; then PREV="$(cat current_image)"; fi

healthy() {
  for _ in $(seq 1 40); do
    if curl -fsS --max-time 3 http://127.0.0.1:3000/health >/dev/null 2>&1; then
      return 0
    fi
    sleep 3
  done
  return 1
}

export NOVA_IMAGE="$IMAGE"
docker compose up -d --remove-orphans

if healthy; then
  # One-time bootstrap data. The check is a cheap count and skipped once the database has
  # place lists, so normal deploys never touch them.
  dburl=$(grep '^DATABASE_URL=' .env | cut -d= -f2-)
  if command -v psql >/dev/null 2>&1; then
    db_count() { psql "$dburl" -At -v ON_ERROR_STOP=1 -c "$1"; }
  else
    db_count() {
      docker run --rm -e PGURL="$dburl" postgres:16-alpine \
        sh -c 'exec psql "$PGURL" -At -v ON_ERROR_STOP=1 -c "$1"' _ "$1"
    }
  fi

  places=$(db_count 'SELECT count(*) FROM geo_countries')
  if [ "${places//[[:space:]]/}" = "0" ]; then
    echo "loading GeoNames place lists (first deploy)..."
    DATABASE_URL="$dburl" ./load_geonames.sh
  fi

  echo "$IMAGE" > current_image
  docker image prune -f >/dev/null
  echo "deployed $IMAGE"
  exit 0
fi

echo "health check failed for $IMAGE; last api logs:" >&2
docker compose logs --tail=80 api >&2 || true
if [ -n "$PREV" ]; then
  echo "rolling back to $PREV" >&2
  NOVA_IMAGE="$PREV" docker compose up -d api
fi
exit 1
