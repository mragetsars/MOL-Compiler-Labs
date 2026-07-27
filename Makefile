.PHONY: help setup generate build run parse ast check compile assemble test verify clean all

help:
	@printf '%s\n' 'make setup   Prepare external tools' 'make generate Generate ANTLR sources' 'make build   Compile the compiler' 'make parse FILE=path Validate syntax' 'make ast FILE=path Print the AST summary' 'make check FILE=path Run semantic analysis' 'make compile FILE=path Generate Jasmin source' 'make run FILE=path Compile and execute on the JVM' 'make test    Run the complete regression suite' 'make verify  Require Jasmin/JVM integration tests' 'make clean   Remove generated files'

setup:
	./scripts/setup.sh

generate:
	./scripts/generate_parser.sh

build:
	./scripts/build.sh

parse: build
	@test -n "$(FILE)" || { echo 'FILE is required' >&2; exit 2; }
	java -cp build/classes:.tools/antlr-4.13.1-complete.jar mol.cli.MolCompiler --parse-only "$(FILE)"

ast: build
	@test -n "$(FILE)" || { echo 'FILE is required' >&2; exit 2; }
	java -cp build/classes:.tools/antlr-4.13.1-complete.jar mol.cli.MolCompiler --print-ast "$(FILE)"

check: build
	@test -n "$(FILE)" || { echo 'FILE is required' >&2; exit 2; }
	java -cp build/classes:.tools/antlr-4.13.1-complete.jar mol.cli.MolCompiler --check "$(FILE)"

compile: build
	@test -n "$(FILE)" || { echo 'FILE is required' >&2; exit 2; }
	./scripts/compile.sh "$(FILE)" "$(or $(OUT),build/generated)"

assemble:
	./scripts/assemble.sh "$(or $(OUT),build/generated)"

run:
	@test -n "$(FILE)" || { echo 'FILE is required' >&2; exit 2; }
	./scripts/run.sh "$(FILE)" "$(or $(OUT),build/run)"

test:
	./scripts/test.sh

verify:
	python3 tests/codegen/run_tests.py --require-jasmin

clean:
	./scripts/clean.sh

all: build verify
