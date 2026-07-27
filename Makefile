.PHONY: help setup generate build run test verify clean all

help:
	@printf '%s\n' 'make setup   Prepare external tools' 'make generate Generate ANTLR sources' 'make build   Compile the parser' 'make run FILE=path Parse one MOL file' 'make test    Run parser tests' 'make verify  Run all available checks' 'make clean   Remove generated files'

setup:
	./scripts/setup.sh

generate:
	./scripts/generate_parser.sh

build:
	./scripts/build.sh

run: build
	@test -n "$(FILE)" || { echo 'FILE is required' >&2; exit 2; }
	java -cp build/classes:.tools/antlr-4.13.1-complete.jar SimpleLang --parse-only "$(FILE)"

test:
	./scripts/test.sh

verify: test

clean:
	./scripts/clean.sh

all: build verify
