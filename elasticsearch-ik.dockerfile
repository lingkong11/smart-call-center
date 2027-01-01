# syntax=docker/dockerfile:1
# Elasticsearch + IK plugin pinned to the exact same 8.19.x patch version.
# Build-time installation ensures offline images keep the analyzer after docker save/load.
ARG STACK_VERSION=8.19.27
FROM docker.elastic.co/elasticsearch/elasticsearch:${STACK_VERSION}

ARG STACK_VERSION
ARG IK_URL=https://release.infinilabs.com/analysis-ik/stable/elasticsearch-analysis-ik-${STACK_VERSION}.zip

RUN bin/elasticsearch-plugin install --batch "${IK_URL}" \
 && bin/elasticsearch-plugin list | grep -qx "analysis-ik"

ENV discovery.type=single-node \
    xpack.security.enabled=false \
    xpack.security.http.ssl.enabled=false \
    xpack.monitoring.collection.enabled=false \
    ES_JAVA_OPTS="-Xms1g -Xmx1g"

EXPOSE 9200
