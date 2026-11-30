# Keep the existing PostgreSQL major version, Alpine libc and data-directory layout.
FROM postgres:17.6-alpine AS build
RUN apk add --no-cache build-base clang19 llvm19-dev git
RUN git clone --branch v0.8.2 --depth 1 https://github.com/pgvector/pgvector.git /tmp/pgvector
RUN cd /tmp/pgvector && make OPTFLAGS="" && make install
FROM postgres:17.6-alpine
COPY --from=build /usr/local/lib/postgresql/vector.so /usr/local/lib/postgresql/
COPY --from=build /usr/local/share/postgresql/extension/vector* /usr/local/share/postgresql/extension/
