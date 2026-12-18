#!/usr/bin/env bash
# Loads countries, states and cities (over 15,000 people) from GeoNames into geo_countries,
# geo_states and geo_cities, for the admin pricing explorer.
#
# Data: GeoNames (https://www.geonames.org), CC BY 4.0. Credit it wherever the lists are shown.
# Safe to re-run: rows are upserted, and the Google ids already looked up are kept.
# deploy.sh runs this automatically the first time (when geo_countries is empty), so a fresh
# environment needs no manual seeding. Run it by hand to refresh the place lists.
#
# Needs curl, unzip and python3; runs SQL through psql, or the postgres:16-alpine image via docker
# when psql is not installed (as on the API host).
#
# Usage: DATABASE_URL=postgres://... scripts/load_geonames.sh
set -euo pipefail

: "${DATABASE_URL:?set DATABASE_URL}"
work="$(mktemp -d /tmp/geonames.XXXXXX)"
trap 'rm -rf "$work"' EXIT

base="https://download.geonames.org/export/dump"
curl -fsSL "$base/countryInfo.txt" -o "$work/countryInfo.txt"
curl -fsSL "$base/admin1CodesASCII.txt" -o "$work/admin1.txt"
curl -fsSL "$base/cities15000.zip" -o "$work/cities.zip"
unzip -q -o "$work/cities.zip" -d "$work"

# Turn the dumps into clean tab-separated files that COPY reads safely.
python3 -I - "$work" <<'PY'
import sys, os
work = sys.argv[1]
def clean(s): return s.replace('\\', ' ').replace('\t', ' ').replace('\r', ' ').replace('\n', ' ').strip()
def out(name, rows):
    with open(os.path.join(work, name), 'w', encoding='utf-8') as f:
        for r in rows: f.write('\t'.join('\\N' if v in (None, '') else clean(str(v)) for v in r) + '\n')

countries = []
for line in open(os.path.join(work, 'countryInfo.txt'), encoding='utf-8'):
    if line.startswith('#') or not line.strip(): continue
    c = line.rstrip('\n').split('\t')
    countries.append((c[0], c[4], c[10], c[7] or 0, c[5]))
out('countries.tsv', countries)
isos = {c[0] for c in countries}

states = []
for line in open(os.path.join(work, 'admin1.txt'), encoding='utf-8'):
    c = line.rstrip('\n').split('\t')
    if len(c) < 4: continue
    iso, code = c[0].split('.', 1)
    if iso in isos: states.append((c[0], iso, code, c[1], c[3]))
out('states.tsv', states)
state_ids = {s[0] for s in states}

# Places that are towns and cities, not neighbourhoods (PPLX) or abandoned/historical ones.
skip = {'PPLX', 'PPLH', 'PPLQ', 'PPLW', 'PPLCH'}
cities = []
for line in open(os.path.join(work, 'cities15000.txt'), encoding='utf-8'):
    c = line.rstrip('\n').split('\t')
    if c[6] != 'P' or c[7] in skip or c[8] not in isos: continue
    sid = f'{c[8]}.{c[10]}'
    cities.append((c[0], c[8], sid if sid in state_ids else None, c[1], c[2], c[14] or 0, c[4], c[5]))
out('cities.tsv', cities)
print(f'{len(countries)} countries, {len(states)} states, {len(cities)} cities')
PY

if command -v psql >/dev/null 2>&1; then
  data_dir="$work"
  run_psql() { psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -q; }
elif command -v docker >/dev/null 2>&1; then
  data_dir="/data"
  chmod -R a+rX "$work"
  run_psql() {
    docker run --rm -i --network host -e PGURL="$DATABASE_URL" -v "$work:/data:ro" postgres:16-alpine \
      sh -c 'exec psql "$PGURL" -v ON_ERROR_STOP=1 -q'
  }
else
  echo "load_geonames.sh needs psql or docker" >&2
  exit 1
fi

run_psql <<SQL
BEGIN;
CREATE TEMP TABLE s_countries (iso text, name text, currency text, population bigint, capital text) ON COMMIT DROP;
CREATE TEMP TABLE s_states (id text, country_iso text, code text, name text, geoname_id bigint) ON COMMIT DROP;
CREATE TEMP TABLE s_cities (geoname_id bigint, country_iso text, state_id text, name text, ascii_name text,
                            population bigint, lat double precision, lng double precision) ON COMMIT DROP;
\copy s_countries FROM '$data_dir/countries.tsv'
\copy s_states FROM '$data_dir/states.tsv'
\copy s_cities FROM '$data_dir/cities.tsv'

INSERT INTO geo_countries (iso, name, currency, population, capital)
SELECT iso, name, currency, population, capital FROM s_countries
ON CONFLICT (iso) DO UPDATE SET name = EXCLUDED.name, currency = EXCLUDED.currency,
    population = EXCLUDED.population, capital = EXCLUDED.capital;

INSERT INTO geo_states (id, country_iso, code, name, geoname_id)
SELECT id, country_iso, code, name, geoname_id FROM s_states
ON CONFLICT (id) DO UPDATE SET name = EXCLUDED.name, geoname_id = EXCLUDED.geoname_id;

INSERT INTO geo_cities (geoname_id, country_iso, state_id, name, ascii_name, population, lat, lng)
SELECT geoname_id, country_iso, state_id, name, ascii_name, population, lat, lng FROM s_cities
ON CONFLICT (geoname_id) DO UPDATE SET state_id = EXCLUDED.state_id, name = EXCLUDED.name,
    ascii_name = EXCLUDED.ascii_name, population = EXCLUDED.population, lat = EXCLUDED.lat, lng = EXCLUDED.lng;

-- A state's size and rough centre from its cities, until Google gives its real bounds.
UPDATE geo_states s SET population = c.pop,
    center_lat = COALESCE(s.center_lat, c.lat), center_lng = COALESCE(s.center_lng, c.lng)
FROM (SELECT state_id, sum(population) AS pop,
             sum(lat * population) / NULLIF(sum(population), 0) AS lat,
             sum(lng * population) / NULLIF(sum(population), 0) AS lng
      FROM geo_cities WHERE state_id IS NOT NULL GROUP BY state_id) c
WHERE c.state_id = s.id;
COMMIT;
SQL
echo "GeoNames loaded."
