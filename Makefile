BASH ?= bash

.PHONY: help setup generate build run parse ast check compile assemble test verify lint clean all

help:
	@printf '%s\n' \
	  'make setup             Validate tools and prepare ANTLR' \
	  'make generate          Generate lexer and parser sources' \
	  'make build             Compile Java sources and create the compiler JAR' \
	  'make parse FILE=path   Validate MOL syntax' \
	  'make ast FILE=path     Print the assignment AST summary' \
	  'make check FILE=path   Run semantic analysis' \
	  'make compile FILE=path Generate Jasmin source (OUT=directory optional)' \
	  'make assemble          Assemble Jasmin files (OUT=directory optional)' \
	  'make run FILE=path     Compile, assemble, verify, and execute a program' \
	  'make test              Run fast and available integration tests' \
	  'make verify            Require full Jasmin/JVM integration verification' \
	  'make lint              Run shell, Python, whitespace, and javac checks' \
	  'make clean             Remove generated files safely' \
	  'make all               Run lint and full verification'

setup:
	$(BASH) scripts/setup.sh

generate:
	$(BASH) scripts/generate_parser.sh

build:
	$(BASH) scripts/build.sh

parse: build
	@test -n "$(FILE)" || { echo 'FILE is required' >&2; exit 2; }
	java -jar build/mol-compiler.jar --parse-only "$(FILE)"

ast: build
	@test -n "$(FILE)" || { echo 'FILE is required' >&2; exit 2; }
	java -jar build/mol-compiler.jar --print-ast "$(FILE)"

check: build
	@test -n "$(FILE)" || { echo 'FILE is required' >&2; exit 2; }
	java -jar build/mol-compiler.jar --check "$(FILE)"

compile: build
	@test -n "$(FILE)" || { echo 'FILE is required' >&2; exit 2; }
	$(BASH) scripts/compile.sh "$(FILE)" "$(or $(OUT),build/generated)"

assemble:
	$(BASH) scripts/assemble.sh "$(or $(OUT),build/generated)"

run:
	@test -n "$(FILE)" || { echo 'FILE is required' >&2; exit 2; }
	$(BASH) scripts/run.sh "$(FILE)" "$(or $(OUT),build/run)"

test:
	$(BASH) scripts/test.sh

verify:
	$(BASH) scripts/verify.sh

lint:
	$(BASH) scripts/lint.sh

clean:
	$(BASH) scripts/clean.sh

all: lint verify
