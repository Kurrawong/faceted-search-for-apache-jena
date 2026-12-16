#!/bin/sh
# Licensed under the terms of http://www.apache.org/licenses/LICENSE-2.0
#
# Does the runtime image run the Docker quick start in docs/01-user-guide.md?
#
# The script copies books.ttl and config.ttl from the user guide (steps 2 and
# 3), starts the image as the quick start says, and runs the query of step 5
# and the update of step 6. A change to the guide, the Dockerfile or the index
# code that breaks the quick start makes this script exit 1.
#
# Run: sh build-files/docker/test/test-runtime-quickstart.sh IMAGE
# Example: sh build-files/docker/test/test-runtime-quickstart.sh faceted-search-for-apache-jena:scan

set -u

IMAGE=${1:?usage: test-runtime-quickstart.sh IMAGE}
HERE=$(cd "$(dirname "$0")" && pwd)
GUIDE="$HERE/../../../docs/01-user-guide.md"
PORT=${PORT:-3030}
NAME=quickstart-smoke-$$
WORK=$(mktemp -d)

cleanup() {
  docker rm -f "$NAME" >/dev/null 2>&1
  rm -rf "$WORK"
}
trap cleanup EXIT

# Print the first ```turtle block after the heading given as $1.
turtle_after() {
  awk -v heading="$1" '
    $0 == heading { found = 1; next }
    found && /^```turtle/ { inside = 1; next }
    inside && /^```/ { exit }
    inside { print }
  ' "$GUIDE"
}

turtle_after '### 2. Write the data' > "$WORK/books.ttl"
turtle_after '### 3. Write the configuration' > "$WORK/config.ttl"
for f in books.ttl config.ttl; do
  if [ ! -s "$WORK/$f" ]; then
    echo "FAIL: no turtle block for $f in $GUIDE"
    exit 1
  fi
done

docker run -d --name "$NAME" -p "$PORT:3030" \
  -v "$WORK/config.ttl:/config.ttl:ro" \
  -v "$WORK/books.ttl:/books.ttl:ro" \
  "$IMAGE" >/dev/null || exit 1

# Wait up to 60 s for the server.
i=0
until curl -sf "http://localhost:$PORT/books/query" --data-urlencode 'query=ASK {}' >/dev/null 2>&1; do
  i=$((i + 1))
  if [ "$i" -ge 60 ]; then
    echo "FAIL: server did not start in 60 s"
    docker logs "$NAME"
    exit 1
  fi
  sleep 1
done

QUERY='PREFIX luc: <urn:jena:lucene:index#>
SELECT ?entity WHERE {
  (?hit ?entity ?score) luc:query ("default" "default" "learning" "" "" 10 0) .
} ORDER BY ?entity'

query() {
  curl -sf "http://localhost:$PORT/books/query" \
    -H 'Accept: text/csv' --data-urlencode "query=$QUERY" | tr -d '\r' | tail -n +2
}

failures=0
check() {
  if [ "$2" = "$3" ]; then
    echo "ok: $1"
  else
    echo "FAIL: $1"
    echo "  expected: $(printf '%s' "$3" | tr '\n' ' ')"
    echo "  actual:   $(printf '%s' "$2" | tr '\n' ' ')"
    failures=$((failures + 1))
  fi
}

check "step 5 query returns book1" "$(query)" "http://example.org/book1"

curl -sf "http://localhost:$PORT/books/update" --data-urlencode 'update=
PREFIX ex:   <http://example.org/>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
INSERT DATA { ex:book3 a ex:Book ; rdfs:label "Deep learning" ; ex:category "Technology" . }' \
  >/dev/null || { echo "FAIL: step 6 update was refused"; failures=$((failures + 1)); }

check "step 6 update indexes book3" "$(query)" "http://example.org/book1
http://example.org/book3"

if [ "$failures" -ne 0 ]; then
  docker logs "$NAME"
  exit 1
fi
echo "Quick start smoke test passed"
