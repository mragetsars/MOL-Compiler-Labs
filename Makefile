.PHONY: help setup generate build run parse ast check test verify clean all

help:
	@printf '%s\n' 'make setup   Prepare external tools' 'make generate Generate ANTLR sources' 'make build   Compile the compiler front end' 'make parse FILE=path Validate syntax' 'make ast FILE=path Print the AST summary' 'make check FILE=path Run semantic analysis' 'make test    Run AST and semantic tests' 'make verify  Run all available checks' 'make clean   Remove generated files'

setup:
	./scripts/setup.sh

generate:
	./scripts/generate_parser.sh

build:
	./scripts/build.sh

run: check

parse: build
	@test -n "$(FILE)" || { echo 'FILE is required' >&2; exit 2; }
	java -cp build/classes:.tools/antlr-4.13.1-complete.jar SimpleLang --parse-only "$(FILE)"

ast: build
	@test -n "$(FILE)" || { echo 'FILE is required' >&2; exit 2; }
	java -cp build/classes:.tools/antlr-4.13.1-complete.jar SimpleLang --print-ast "$(FILE)"

check: build
	@test -n "$(FILE)" || { echo 'FILE is required' >&2; exit 2; }
	java -cp build/classes:.tools/antlr-4.13.1-complete.jar SimpleLang --check "$(FILE)"

test:
	./scripts/test.sh

verify: test

clean:
	./scripts/clean.sh

all: build verify
