package main.visitor;

import main.ast.core.Program;
import main.ast.declarations.Method;
import main.ast.declarations.MethodDecl;
import main.ast.declarations.ModuleDecl;
import main.ast.declarations.Parameter;
import main.ast.declarations.StructDecl;
import main.ast.declarations.Var;
import main.ast.declarations.VarDecl;
import main.ast.expressions.BinaryExpression;
import main.ast.expressions.ConstantExpression;
import main.ast.expressions.ConstructorCall;
import main.ast.expressions.Expression;
import main.ast.expressions.Location;
import main.ast.expressions.MemberLoc;
import main.ast.expressions.MethodCall;
import main.ast.expressions.MethodCallLoc;
import main.ast.expressions.ParanthesisExpr;
import main.ast.expressions.SimpleLoc;
import main.ast.expressions.ThisLoc;
import main.ast.expressions.UnaryExpression;
import main.ast.expressions.UnaryOpExpr;
import main.ast.expressions.literals.BoolLiteral;
import main.ast.expressions.literals.CharLiteral;
import main.ast.expressions.literals.DoubleLiteral;
import main.ast.expressions.literals.FloatLiteral;
import main.ast.expressions.literals.IntLiteral;
import main.ast.expressions.operators.BinaryOperator;
import main.ast.expressions.operators.UnaryOperator;
import main.ast.statements.AssignStmt;
import main.ast.statements.Block;
import main.ast.statements.BreakJump;
import main.ast.statements.ContinueJump;
import main.ast.statements.ForStmt;
import main.ast.statements.IfStmt;
import main.ast.statements.InputStmt;
import main.ast.statements.MethodCallStmt;
import main.ast.statements.OutputStmt;
import main.ast.statements.ReturnStmt;
import main.ast.statements.Statement;
import main.ast.statements.VarDeclStmt;
import main.ast.statements.WhileStmt;
import main.ast.types.AccessModifier;
import main.ast.types.Identifier;
import main.ast.types.PrimitiveType;
import main.ast.types.UserDefinedType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Generates Jasmin assembly for the complete SimpleLang AST.
 *
 * <p>The visitor performs a program-indexing pass before emission because the
 * provided phase-four template does not include the symbol table and resolved
 * expression types produced in earlier phases. Generated classes use a stack
 * and local limit of 128, as required by the assignment.</p>
 */
public final class CodeGenerator extends Visitor<String> {
    private static final int JVM_LIMIT = 128;
    private static final String INDENT = "    ";

    private final Path outputDirectory;
    private final List<Path> generatedFiles = new ArrayList<>();
    private final Deque<LoopLabels> loopLabels = new ArrayDeque<>();

    private ProgramModel model;
    private ProgramModel.ClassInfo currentClass;
    private MethodContext methodContext;
    private StringBuilder output;
    private boolean currentClassUsesInput;
    private int labelCounter;

    public CodeGenerator() {
        this(Paths.get("codeGenOutput"));
    }

    public CodeGenerator(String outputDirectory) {
        this(Paths.get(outputDirectory));
    }

    public CodeGenerator(Path outputDirectory) {
        this.outputDirectory = Objects.requireNonNull(outputDirectory, "outputDirectory")
                .toAbsolutePath()
                .normalize();
    }

    public List<Path> getGeneratedFiles() {
        return List.copyOf(generatedFiles);
    }

    @Override
    public String visit(Program program) {
        try {
            model = new ProgramModel(program);
            generatedFiles.clear();
            labelCounter = 0;
            List<GeneratedUnit> units = new ArrayList<>();
            for (ProgramModel.ClassInfo classInfo : model.classes()) {
                units.add(generateClass(classInfo));
            }
            writeGeneratedUnits(units);
            return outputDirectory.toString();
        } catch (IOException exception) {
            throw new CodeGenerationException(
                    "Could not write Jasmin output to " + outputDirectory, exception);
        }
    }

    private void prepareOutputDirectory() throws IOException {
        Files.createDirectories(outputDirectory);
        try (DirectoryStream<Path> files = Files.newDirectoryStream(outputDirectory, "*.j")) {
            for (Path file : files) {
                Files.deleteIfExists(file);
            }
        }
    }

    private void writeGeneratedUnits(List<GeneratedUnit> units) throws IOException {
        Files.createDirectories(outputDirectory);
        Map<GeneratedUnit, Path> stagedFiles = new LinkedHashMap<>();
        try {
            for (GeneratedUnit unit : units) {
                Path target = outputDirectory.resolve(unit.fileName());
                if (target.getParent() != null) {
                    Files.createDirectories(target.getParent());
                }
                Path temporary = Files.createTempFile(
                        target.getParent(), "." + target.getFileName(), ".tmp");
                Files.writeString(temporary, unit.content(), StandardCharsets.UTF_8);
                stagedFiles.put(unit, temporary);
            }

            prepareOutputDirectory();
            for (Map.Entry<GeneratedUnit, Path> staged : stagedFiles.entrySet()) {
                GeneratedUnit unit = staged.getKey();
                Path temporary = staged.getValue();
                Path target = outputDirectory.resolve(unit.fileName());
                try {
                    Files.move(
                            temporary,
                            target,
                            StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
                }
                generatedFiles.add(target);
            }
        } finally {
            for (Path temporary : stagedFiles.values()) {
                Files.deleteIfExists(temporary);
            }
        }
    }

    private GeneratedUnit generateClass(ProgramModel.ClassInfo classInfo) {
        currentClass = classInfo;
        methodContext = null;
        output = new StringBuilder(4096);
        currentClassUsesInput = classUsesInput();

        emitRaw(".class public " + JasminSyntax.className(currentClass.name));
        emitRaw(".super " + JasminSyntax.className(currentClass.superName));
        blankLine();

        emitFields();
        emitDefaultConstructor();
        emitAllFieldsConstructor();

        for (ProgramModel.MethodInfo methodInfo : currentClass.ownMethods) {
            generateMethod(methodInfo);
        }
        for (ProgramModel.BridgeInfo bridge : currentClass.bridges) {
            generateIncludeBridge(bridge);
        }
        generateJvmMainWrapperIfApplicable();

        return new GeneratedUnit(currentClass.name + ".j", output.toString());
    }

    private void emitFields() {
        for (ProgramModel.FieldInfo field : currentClass.fields.values()) {
            String access = field.access == AccessModifier.PRIVATE ? "private" : "public";
            emitRaw(".field " + access + " " + JasminSyntax.identifier(field.name)
                    + " " + field.type.descriptor());
        }
        for (String includedClass : currentClass.extraIncludes) {
            emitRaw(".field private " + JasminSyntax.identifier(includeFieldName(includedClass))
                    + " L" + includedClass + ";");
        }
        if (currentClassUsesInput) {
            emitRaw(".field private static " + JasminSyntax.identifier("$scanner")
                    + " Ljava/util/Scanner;");
        }
        if (!currentClass.fields.isEmpty()
                || !currentClass.extraIncludes.isEmpty()
                || currentClassUsesInput) {
            blankLine();
        }
        emitStaticInitializerIfNeeded();
    }

    private void emitStaticInitializerIfNeeded() {
        if (!currentClassUsesInput) {
            return;
        }
        emitRaw(".method static <clinit>()V");
        emitLimits();
        emit("new java/util/Scanner");
        emit("dup");
        emit("getstatic java/lang/System/in Ljava/io/InputStream;");
        emit("invokespecial java/util/Scanner/<init>(Ljava/io/InputStream;)V");
        emit("putstatic " + JasminSyntax.memberReference(currentClass.name, "$scanner")
                + " Ljava/util/Scanner;");
        emit("return");
        emitRaw(".end method");
        blankLine();
    }

    private boolean classUsesInput() {
        for (ProgramModel.MethodInfo method : currentClass.ownMethods) {
            if (containsInput(method.source.getBody())) {
                return true;
            }
        }
        return false;
    }

    private boolean containsInput(Statement statement) {
        if (statement instanceof InputStmt) {
            return true;
        }
        if (statement instanceof Block block) {
            return block.getStatements().stream().anyMatch(this::containsInput);
        }
        if (statement instanceof IfStmt ifStmt) {
            return containsInput(ifStmt.getThenBranch())
                    || (ifStmt.getElseBranch() != null && containsInput(ifStmt.getElseBranch()));
        }
        if (statement instanceof ForStmt forStmt) {
            return forStmt.getInitializers().stream().anyMatch(this::containsInput)
                    || containsInput(forStmt.getBody());
        }
        if (statement instanceof WhileStmt whileStmt) {
            return containsInput(whileStmt.getBody());
        }
        return false;
    }

    private void emitDefaultConstructor() {
        emitRaw(".method public <init>()V");
        emitLimits();
        emit("aload_0");
        emit("invokespecial " + JasminSyntax.memberReference(currentClass.superName, "<init>")
                + "()V");

        MethodContext previous = methodContext;
        methodContext = constructorContext();
        methodContext.pushScope();
        try {
            for (String includedClass : currentClass.extraIncludes) {
                emit("aload_0");
                emit("new " + JasminSyntax.className(includedClass));
                emit("dup");
                emit("invokespecial " + JasminSyntax.memberReference(includedClass, "<init>") + "()V");
                emit("putfield "
                        + JasminSyntax.memberReference(
                                currentClass.name, includeFieldName(includedClass))
                        + " L" + includedClass + ";");
            }

            for (ProgramModel.FieldInfo field : currentClass.fields.values()) {
                if (field.source.getConstructorCall() != null) {
                    emit("aload_0");
                    emitExpressionAs(field.source.getConstructorCall(), field.type);
                    emit("putfield " + JasminSyntax.memberReference(field.owner, field.name)
                            + " " + field.type.descriptor());
                }
            }
        } finally {
            methodContext.popScope();
            methodContext = previous;
        }

        emit("return");
        emitRaw(".end method");
        blankLine();
    }

    private void emitAllFieldsConstructor() {
        if (currentClass.fields.isEmpty()) {
            return;
        }
        List<ProgramModel.FieldInfo> fields = new ArrayList<>(currentClass.fields.values());
        String descriptor = fields.stream()
                .map(field -> field.type.descriptor())
                .reduce("", String::concat);
        emitRaw(".method public <init>(" + descriptor + ")V");
        emitLimits();
        emit("aload_0");
        emit("invokespecial " + JasminSyntax.memberReference(currentClass.name, "<init>")
                + "()V");

        int slot = 1;
        for (ProgramModel.FieldInfo field : fields) {
            ensureSlotFits(slot, field.type, "constructor parameter '" + field.name + "'");
            emit("aload_0");
            emitLocalInstruction(field.type.loadOpcode(), slot);
            emit("putfield " + JasminSyntax.memberReference(field.owner, field.name)
                            + " " + field.type.descriptor());
            slot += field.type.slotWidth();
        }
        emit("return");
        emitRaw(".end method");
        blankLine();
    }

    private void generateMethod(ProgramModel.MethodInfo methodInfo) {
        Method method = methodInfo.source;
        String access = methodInfo.access == AccessModifier.PRIVATE ? "private" : "public";
        emitRaw(".method " + access + " " + JasminSyntax.identifier(methodInfo.name)
                + methodInfo.descriptor());
        emitLimits();

        MethodContext previous = methodContext;
        methodContext = new MethodContext(methodInfo.returnType);
        methodContext.pushScope();
        try {
            for (int index = 0; index < method.getParameters().size(); index++) {
                Parameter parameter = method.getParameters().get(index);
                JvmType parameterType = methodInfo.parameterTypes.get(index);
                methodContext.declare(parameter.getName().getName(), parameterType, parameter);
            }

            if (!methodInfo.returnType.isVoid() && !definitelyReturns(method.getBody())) {
                throw new CodeGenerationException(method,
                        "Non-void method '" + methodInfo.name + "' may finish without returning a value");
            }

            method.getBody().accept(this);
            if (methodInfo.returnType.isVoid() && !definitelyTerminates(method.getBody())) {
                emit("return");
            }
        } finally {
            methodContext.popScope();
            methodContext = previous;
        }

        emitRaw(".end method");
        blankLine();
    }

    private void generateIncludeBridge(ProgramModel.BridgeInfo bridge) {
        ProgramModel.MethodInfo method = bridge.exposedMethod;
        emitRaw(".method public " + JasminSyntax.identifier(method.name)
                + method.descriptor());
        emitLimits();
        emit("aload_0");
        emit("getfield "
                + JasminSyntax.memberReference(
                        currentClass.name, includeFieldName(bridge.targetInclude))
                + " L" + bridge.targetInclude + ";");

        int slot = 1;
        for (JvmType parameterType : method.parameterTypes) {
            ensureSlotFits(slot, parameterType, "include-bridge parameter");
            emitLocalInstruction(parameterType.loadOpcode(), slot);
            slot += parameterType.slotWidth();
        }
        emit("invokevirtual "
                + JasminSyntax.memberReference(bridge.targetInclude, method.name)
                + method.descriptor());
        emit(method.returnType.returnOpcode());
        emitRaw(".end method");
        blankLine();
    }

    private void generateJvmMainWrapperIfApplicable() {
        if (!"Main".equals(currentClass.name) || !currentClass.module) {
            return;
        }

        ProgramModel.MethodInfo entryPoint = currentClass.availableMethods.values().stream()
                .filter(method -> method.name.equals("main"))
                .filter(method -> method.parameterTypes.isEmpty())
                .filter(method -> method.returnType.isVoid())
                .filter(method -> method.access == AccessModifier.PUBLIC)
                .findFirst()
                .orElse(null);
        if (entryPoint == null) {
            return;
        }

        emitRaw(".method public static main([Ljava/lang/String;)V");
        emitLimits();
        emit("new Main");
        emit("dup");
        emit("invokespecial Main/<init>()V");
        emit("invokevirtual Main/main()V");
        emit("return");
        emitRaw(".end method");
        blankLine();
    }

    @Override
    public String visit(ModuleDecl moduleDecl) {
        return moduleDecl.getModule().accept(this);
    }

    @Override
    public String visit(main.ast.declarations.Module module) {
        // Classes are indexed and emitted from visit(Program), so a module node
        // has no second independent emission step here.
        return null;
    }

    @Override
    public String visit(StructDecl structDecl) {
        return structDecl.getStruct().accept(this);
    }

    @Override
    public String visit(main.ast.declarations.Struct struct) {
        // Struct classes are indexed and emitted from visit(Program).
        return null;
    }

    @Override
    public String visit(MethodDecl methodDecl) {
        return methodDecl.getMethod().accept(this);
    }

    @Override
    public String visit(Method method) {
        generateMethod(currentClass.methodForNode(method));
        return null;
    }

    @Override
    public String visit(Parameter parameter) {
        // Parameter slots are allocated at method entry by generateMethod().
        return null;
    }

    @Override
    public String visit(Var var) {
        // Variable metadata is consumed by declaration/field emission visitors.
        return null;
    }

    @Override
    public String visit(VarDecl varDecl) {
        // Field declarations are emitted during class generation from ProgramModel.
        return null;
    }

    @Override
    public String visit(Block block) {
        requireMethodContext(block);
        methodContext.pushScope();
        try {
            for (Statement statement : block.getStatements()) {
                statement.accept(this);
            }
        } finally {
            methodContext.popScope();
        }
        return null;
    }

    @Override
    public String visit(VarDeclStmt varDeclStmt) {
        requireMethodContext(varDeclStmt);
        Var variable = varDeclStmt.getVar();
        JvmType variableType = ProgramModel.typeOf(variable);
        validateValueType(variableType, variable, "local variable");
        validateKnownReference(variableType, variable);

        LocalVariable local = methodContext.declare(
                variable.getName().getName(), variableType, variable);
        Expression initializer = varDeclStmt.getInitial();
        if (initializer == null && variable.getConstructorCall() != null) {
            initializer = variable.getConstructorCall();
        }
        if (initializer == null) {
            emit(variableType.defaultValueOpcode());
        } else {
            emitExpressionAs(initializer, variableType);
        }
        emitLocalInstruction(variableType.storeOpcode(), local.slot);
        return null;
    }

    @Override
    public String visit(AssignStmt assignStmt) {
        storeIntoLocation(assignStmt.getLeft(), targetType ->
                emitExpressionAs(assignStmt.getRight(), targetType));
        return null;
    }

    @Override
    public String visit(MethodCallStmt methodCallStmt) {
        JvmType result = emitMethodCall(methodCallStmt.getMethodCall());
        if (!result.isVoid()) {
            emit(result.slotWidth() == 2 ? "pop2" : "pop");
        }
        return null;
    }

    @Override
    public String visit(ReturnStmt returnStmt) {
        requireMethodContext(returnStmt);
        JvmType expected = methodContext.returnType;
        if (returnStmt.getValue() == null) {
            if (!expected.isVoid()) {
                throw new CodeGenerationException(returnStmt,
                        "A value of type " + expected + " must be returned");
            }
            emit("return");
            return null;
        }
        if (expected.isVoid()) {
            throw new CodeGenerationException(returnStmt,
                    "Void method cannot return a value");
        }
        emitExpressionAs(returnStmt.getValue(), expected);
        emit(expected.returnOpcode());
        return null;
    }

    @Override
    public String visit(IfStmt ifStmt) {
        String elseLabel = newLabel("if_else");
        boolean thenTerminates = definitelyTerminates(ifStmt.getThenBranch());
        boolean hasElse = ifStmt.getElseBranch() != null;
        boolean elseTerminates = hasElse && definitelyTerminates(ifStmt.getElseBranch());
        String endLabel = (!hasElse || !thenTerminates || !elseTerminates)
                ? newLabel("if_end")
                : null;

        emitBooleanExpression(ifStmt.getCondition());
        emit("ifeq " + elseLabel);
        visitScopedStatement(ifStmt.getThenBranch());
        if (hasElse && !thenTerminates) {
            emit("goto " + endLabel);
        } else if (!hasElse && !thenTerminates) {
            emit("goto " + endLabel);
        }

        emitLabel(elseLabel);
        if (hasElse) {
            visitScopedStatement(ifStmt.getElseBranch());
        }
        if (endLabel != null) {
            emitLabel(endLabel);
        }
        return null;
    }

    @Override
    public String visit(ForStmt forStmt) {
        requireMethodContext(forStmt);
        methodContext.pushScope();
        try {
            for (Statement initializer : forStmt.getInitializers()) {
                initializer.accept(this);
            }

            String conditionLabel = newLabel("for_condition");
            String updateLabel = newLabel("for_update");
            String endLabel = newLabel("for_end");
            emitLabel(conditionLabel);
            if (forStmt.getCondition() != null) {
                emitBooleanExpression(forStmt.getCondition());
                emit("ifeq " + endLabel);
            }

            loopLabels.push(new LoopLabels(endLabel, updateLabel));
            try {
                visitScopedStatement(forStmt.getBody());
            } finally {
                loopLabels.pop();
            }

            emitLabel(updateLabel);
            for (AssignStmt updater : forStmt.getUpdaters()) {
                updater.accept(this);
            }
            emit("goto " + conditionLabel);
            emitLabel(endLabel);
        } finally {
            methodContext.popScope();
        }
        return null;
    }

    @Override
    public String visit(WhileStmt whileStmt) {
        String conditionLabel = newLabel("while_condition");
        String endLabel = newLabel("while_end");
        emitLabel(conditionLabel);
        emitBooleanExpression(whileStmt.getCondition());
        emit("ifeq " + endLabel);

        loopLabels.push(new LoopLabels(endLabel, conditionLabel));
        try {
            visitScopedStatement(whileStmt.getBody());
        } finally {
            loopLabels.pop();
        }
        emit("goto " + conditionLabel);
        emitLabel(endLabel);
        return null;
    }

    @Override
    public String visit(BreakJump breakJump) {
        if (loopLabels.isEmpty()) {
            throw new CodeGenerationException(breakJump, "break may only be used inside a loop");
        }
        emit("goto " + loopLabels.peek().breakLabel);
        return null;
    }

    @Override
    public String visit(ContinueJump continueJump) {
        if (loopLabels.isEmpty()) {
            throw new CodeGenerationException(continueJump, "continue may only be used inside a loop");
        }
        emit("goto " + loopLabels.peek().continueLabel);
        return null;
    }

    @Override
    public String visit(InputStmt inputStmt) {
        storeIntoLocation(inputStmt.getLoc(), this::emitScannerRead);
        return null;
    }

    @Override
    public String visit(OutputStmt outputStmt) {
        JvmType type = inferType(outputStmt.getValue());
        if (type.isVoid()) {
            throw new CodeGenerationException(outputStmt, "Cannot output a void expression");
        }
        emit("getstatic java/lang/System/out Ljava/io/PrintStream;");
        emitExpression(outputStmt.getValue());
        emit("invokevirtual java/io/PrintStream/println" + type.printlnDescriptor());
        return null;
    }

    @Override
    public String visit(MethodCall methodCall) {
        emitMethodCall(methodCall);
        return null;
    }

    @Override
    public String visit(ConstructorCall constructorCall) {
        emitConstructorCall(constructorCall);
        return null;
    }

    @Override
    public String visit(SimpleLoc simpleLoc) {
        emitLoadLocation(simpleLoc);
        return null;
    }

    @Override
    public String visit(MemberLoc memberLoc) {
        emitLoadLocation(memberLoc);
        return null;
    }

    @Override
    public String visit(ThisLoc thisLoc) {
        emitLoadLocation(thisLoc);
        return null;
    }

    @Override
    public String visit(MethodCallLoc methodCallLoc) {
        emitMethodCall(methodCallLoc.getMethodCall());
        return null;
    }

    @Override
    public String visit(ParanthesisExpr paranthesisExpr) {
        emitExpression(paranthesisExpr.getExpression());
        return null;
    }

    @Override
    public String visit(UnaryOpExpr unaryOpExpr) {
        if (unaryOpExpr.getOperator() == UnaryOpExpr.Operator.MINUS) {
            emitUnaryMinus(unaryOpExpr.getOperand());
        } else {
            emitLogicalNot(unaryOpExpr.getOperand());
        }
        return null;
    }

    @Override
    public String visit(UnaryExpression unaryExpression) {
        if (unaryExpression.getOperand() == UnaryOperator.MINUS) {
            emitUnaryMinus(unaryExpression.getExpression());
        } else {
            emitLogicalNot(unaryExpression.getExpression());
        }
        return null;
    }

    @Override
    public String visit(BinaryExpression binaryExpression) {
        emitBinaryExpression(binaryExpression);
        return null;
    }

    @Override
    public String visit(ConstantExpression constantExpression) {
        emitConstant(constantExpression.getValue(), constantExpression);
        return null;
    }

    @Override
    public String visit(IntLiteral intLiteral) {
        emit("ldc " + intLiteral.getValue());
        return null;
    }

    @Override
    public String visit(FloatLiteral floatLiteral) {
        emit("ldc " + formatFloat((float) floatLiteral.getValue()));
        return null;
    }

    @Override
    public String visit(DoubleLiteral doubleLiteral) {
        emit("ldc2_w " + formatFloating(doubleLiteral.getValue()));
        return null;
    }

    @Override
    public String visit(CharLiteral charLiteral) {
        emit("ldc " + (int) charLiteral.getValue());
        return null;
    }

    @Override
    public String visit(BoolLiteral boolLiteral) {
        emit("ldc " + (boolLiteral.getValue() ? 1 : 0));
        return null;
    }

    @Override
    public String visit(Identifier identifier) {
        return identifier.getName();
    }

    @Override
    public String visit(PrimitiveType primitiveType) {
        return JvmType.fromAst(primitiveType).descriptor();
    }

    @Override
    public String visit(UserDefinedType userDefinedType) {
        return JvmType.fromAst(userDefinedType).descriptor();
    }

    private void emitExpression(Expression expression) {
        if (expression == null) {
            throw new CodeGenerationException("Internal error: null expression");
        }
        expression.accept(this);
    }

    private void emitExpressionAs(Expression expression, JvmType targetType) {
        JvmType sourceType = inferType(expression);
        int cost = model.conversionCost(sourceType, targetType);
        if (cost == Integer.MAX_VALUE) {
            throw new CodeGenerationException(expression,
                    "Cannot convert expression of type " + sourceType + " to " + targetType);
        }
        emitExpression(expression);
        emitConversion(sourceType, targetType);
    }

    private JvmType inferType(Expression expression) {
        if (expression instanceof ConstantExpression constant) {
            return typeOfConstant(constant.getValue(), constant);
        }
        if (expression instanceof IntLiteral) {
            return JvmType.INT;
        }
        if (expression instanceof FloatLiteral) {
            return JvmType.FLOAT;
        }
        if (expression instanceof DoubleLiteral) {
            return JvmType.DOUBLE;
        }
        if (expression instanceof CharLiteral) {
            return JvmType.CHAR;
        }
        if (expression instanceof BoolLiteral) {
            return JvmType.BOOL;
        }
        if (expression instanceof Location location) {
            return resolveLocationPath(location).valueType();
        }
        if (expression instanceof MethodCall methodCall) {
            try {
                return resolveMethodCall(methodCall).resolved.method().returnType;
            } catch (CodeGenerationException exception) {
                ConstructorCall constructor = constructorAlternative(methodCall);
                if (constructor != null) {
                    return JvmType.reference(constructor.getName().getName());
                }
                throw exception;
            }
        }
        if (expression instanceof ConstructorCall constructorCall) {
            model.requireClass(constructorCall.getName().getName());
            return JvmType.reference(constructorCall.getName().getName());
        }
        if (expression instanceof ParanthesisExpr parenthesis) {
            return inferType(parenthesis.getExpression());
        }
        if (expression instanceof UnaryExpression unaryExpression) {
            return unaryExpression.getOperand() == UnaryOperator.NOT
                    ? JvmType.BOOL
                    : numericUnaryType(unaryExpression.getExpression());
        }
        if (expression instanceof UnaryOpExpr unaryOpExpr) {
            return unaryOpExpr.getOperator() == UnaryOpExpr.Operator.NOT
                    ? JvmType.BOOL
                    : numericUnaryType(unaryOpExpr.getOperand());
        }
        if (expression instanceof BinaryExpression binary) {
            return inferBinaryType(binary);
        }
        throw new CodeGenerationException(expression,
                "Unsupported expression: " + expression.getClass().getSimpleName());
    }

    private JvmType inferBinaryType(BinaryExpression binary) {
        BinaryOperator operator = binary.getOperator();
        if (operator == BinaryOperator.AND || operator == BinaryOperator.OR
                || isComparison(operator)) {
            validateBinaryOperands(binary);
            return JvmType.BOOL;
        }
        JvmType left = inferType(binary.getLeftOperand());
        JvmType right = inferType(binary.getRightOperand());
        if (!left.isNumeric() || !right.isNumeric()) {
            throw new CodeGenerationException(binary,
                    "Operator '" + operator.getSymbol() + "' requires numeric operands, got "
                            + left + " and " + right);
        }
        return promoteNumeric(left, right);
    }

    private void emitBinaryExpression(BinaryExpression binary) {
        BinaryOperator operator = binary.getOperator();
        if (operator == BinaryOperator.AND || operator == BinaryOperator.OR) {
            emitShortCircuitBoolean(binary);
            return;
        }
        if (isComparison(operator)) {
            emitComparison(binary);
            return;
        }

        JvmType result = inferBinaryType(binary);
        emitExpressionAs(binary.getLeftOperand(), result);
        emitExpressionAs(binary.getRightOperand(), result);
        String prefix = switch (result.kind()) {
            case INT, CHAR -> "i";
            case FLOAT -> "f";
            case DOUBLE -> "d";
            default -> throw new CodeGenerationException(binary,
                    "Invalid arithmetic type: " + result);
        };
        String opcode = switch (operator) {
            case ADDITION -> "add";
            case SUBTRACTION -> "sub";
            case MULTIPLICATION -> "mul";
            case DIVISION -> "div";
            default -> throw new CodeGenerationException(binary,
                    "Unsupported arithmetic operator: " + operator.getSymbol());
        };
        emit(prefix + opcode);
    }

    private void emitShortCircuitBoolean(BinaryExpression binary) {
        validateBooleanOperand(binary.getLeftOperand());
        validateBooleanOperand(binary.getRightOperand());
        String decisiveLabel = newLabel(binary.getOperator() == BinaryOperator.AND
                ? "and_false"
                : "or_true");
        String endLabel = newLabel("boolean_end");

        emitBooleanExpression(binary.getLeftOperand());
        if (binary.getOperator() == BinaryOperator.AND) {
            emit("ifeq " + decisiveLabel);
            emitBooleanExpression(binary.getRightOperand());
            emit("ifeq " + decisiveLabel);
            emit("ldc 1");
            emit("goto " + endLabel);
            emitLabel(decisiveLabel);
            emit("ldc 0");
        } else {
            emit("ifne " + decisiveLabel);
            emitBooleanExpression(binary.getRightOperand());
            emit("ifne " + decisiveLabel);
            emit("ldc 0");
            emit("goto " + endLabel);
            emitLabel(decisiveLabel);
            emit("ldc 1");
        }
        emitLabel(endLabel);
    }

    private void emitComparison(BinaryExpression binary) {
        validateBinaryOperands(binary);
        JvmType left = inferType(binary.getLeftOperand());
        JvmType right = inferType(binary.getRightOperand());
        BinaryOperator operator = binary.getOperator();
        String trueLabel = newLabel("comparison_true");
        String endLabel = newLabel("comparison_end");

        if (left.isNumeric() && right.isNumeric()) {
            JvmType promoted = promoteNumeric(left, right);
            emitExpressionAs(binary.getLeftOperand(), promoted);
            emitExpressionAs(binary.getRightOperand(), promoted);
            if (promoted.isIntLike()) {
                emit(integerComparisonOpcode(operator) + " " + trueLabel);
            } else if (promoted == JvmType.FLOAT) {
                emit(floatCompareOpcode(operator));
                emit(singleValueComparisonOpcode(operator) + " " + trueLabel);
            } else {
                emit(doubleCompareOpcode(operator));
                emit(singleValueComparisonOpcode(operator) + " " + trueLabel);
            }
        } else if (left == JvmType.BOOL && right == JvmType.BOOL) {
            emitExpression(binary.getLeftOperand());
            emitExpression(binary.getRightOperand());
            emit(integerComparisonOpcode(operator) + " " + trueLabel);
        } else if (left.isReference() && right.isReference()) {
            emitExpression(binary.getLeftOperand());
            emitExpression(binary.getRightOperand());
            emit((operator == BinaryOperator.EQUALITY ? "if_acmpeq" : "if_acmpne")
                    + " " + trueLabel);
        } else {
            throw new CodeGenerationException(binary,
                    "Cannot compare " + left + " and " + right);
        }

        emit("ldc 0");
        emit("goto " + endLabel);
        emitLabel(trueLabel);
        emit("ldc 1");
        emitLabel(endLabel);
    }

    private void validateBinaryOperands(BinaryExpression binary) {
        JvmType left = inferType(binary.getLeftOperand());
        JvmType right = inferType(binary.getRightOperand());
        BinaryOperator operator = binary.getOperator();

        if (operator == BinaryOperator.AND || operator == BinaryOperator.OR) {
            if (left != JvmType.BOOL || right != JvmType.BOOL) {
                throw new CodeGenerationException(binary,
                        "Logical operator '" + operator.getSymbol()
                                + "' requires bool operands");
            }
            return;
        }

        if (operator == BinaryOperator.EQUALITY || operator == BinaryOperator.INEQUALITY) {
            if (left.isNumeric() && right.isNumeric()) {
                return;
            }
            if (left == JvmType.BOOL && right == JvmType.BOOL) {
                return;
            }
            if (left.isReference() && right.isReference()
                    && (model.isSubtype(left, right) || model.isSubtype(right, left))) {
                return;
            }
            throw new CodeGenerationException(binary,
                    "Equality operands are incompatible: " + left + " and " + right);
        }

        if (!left.isNumeric() || !right.isNumeric()) {
            throw new CodeGenerationException(binary,
                    "Relational operator '" + operator.getSymbol()
                            + "' requires numeric operands");
        }
    }

    private void emitUnaryMinus(Expression operand) {
        JvmType type = numericUnaryType(operand);
        emitExpression(operand);
        emit(switch (type.kind()) {
            case INT, CHAR -> "ineg";
            case FLOAT -> "fneg";
            case DOUBLE -> "dneg";
            default -> throw new CodeGenerationException(operand,
                    "Unary minus is not supported for " + type);
        });
    }

    private JvmType numericUnaryType(Expression operand) {
        JvmType type = inferType(operand);
        if (!type.isNumeric()) {
            throw new CodeGenerationException(operand,
                    "Unary minus requires a numeric operand, got " + type);
        }
        return type == JvmType.CHAR ? JvmType.INT : type;
    }

    private void emitLogicalNot(Expression operand) {
        validateBooleanOperand(operand);
        String trueLabel = newLabel("not_true");
        String endLabel = newLabel("not_end");
        emitBooleanExpression(operand);
        emit("ifeq " + trueLabel);
        emit("ldc 0");
        emit("goto " + endLabel);
        emitLabel(trueLabel);
        emit("ldc 1");
        emitLabel(endLabel);
    }

    private void emitBooleanExpression(Expression expression) {
        validateBooleanOperand(expression);
        emitExpression(expression);
    }

    private void validateBooleanOperand(Expression expression) {
        JvmType type = inferType(expression);
        if (type != JvmType.BOOL) {
            throw new CodeGenerationException(expression,
                    "Boolean expression required, got " + type);
        }
    }

    private JvmType emitMethodCall(MethodCall methodCall) {
        ResolvedCall call;
        try {
            call = resolveMethodCall(methodCall);
        } catch (CodeGenerationException exception) {
            ConstructorCall constructor = constructorAlternative(methodCall);
            if (constructor != null) {
                return emitConstructorCall(constructor);
            }
            throw exception;
        }
        if (methodCall.getInstance() == null) {
            emit("aload_0");
        } else {
            emitLoadLocation(methodCall.getInstance());
        }
        for (int index = 0; index < methodCall.getArguments().size(); index++) {
            emitExpressionAs(
                    methodCall.getArguments().get(index),
                    call.resolved.method().parameterTypes.get(index));
        }

        ProgramModel.MethodInfo method = call.resolved.method();
        String opcode = method.access == AccessModifier.PRIVATE
                && method.owner.equals(currentClass.name)
                ? "invokespecial"
                : "invokevirtual";
        emit(opcode + " "
                + JasminSyntax.memberReference(call.resolved.invocationOwner(), method.name)
                + method.descriptor());
        return method.returnType;
    }


    private ConstructorCall constructorAlternative(MethodCall methodCall) {
        if (methodCall.getInstance() != null || methodCall.getCallee() == null) {
            return null;
        }
        String name = methodCall.getCallee().getName();
        if (model.findClass(name).isEmpty()) {
            return null;
        }
        ConstructorCall constructor = new ConstructorCall(new Identifier(name));
        constructor.setLine(methodCall.getLine());
        for (Expression argument : methodCall.getArguments()) {
            constructor.addArgument(argument);
        }
        return constructor;
    }

    private ResolvedCall resolveMethodCall(MethodCall methodCall) {
        String receiverClass;
        if (methodCall.getInstance() == null) {
            receiverClass = currentClass.name;
        } else {
            JvmType receiverType = inferType(methodCall.getInstance());
            if (!receiverType.isReference()) {
                throw new CodeGenerationException(methodCall,
                        "Method receiver must be an object, got " + receiverType);
            }
            receiverClass = receiverType.className();
        }
        List<JvmType> argumentTypes = methodCall.getArguments().stream()
                .map(this::inferType)
                .toList();
        ProgramModel.ResolvedMethod resolved = model.resolveMethod(
                receiverClass,
                methodCall.getCallee().getName(),
                argumentTypes,
                currentClass.name);
        return new ResolvedCall(receiverClass, resolved);
    }

    private JvmType emitConstructorCall(ConstructorCall constructorCall) {
        ProgramModel.ClassInfo classInfo = model.requireClass(constructorCall.getName().getName());
        List<JvmType> argumentTypes = constructorCall.getArguments().stream()
                .map(this::inferType)
                .toList();
        List<ProgramModel.FieldInfo> fields = new ArrayList<>(classInfo.fields.values());
        List<JvmType> parameterTypes;

        if (argumentTypes.isEmpty()) {
            parameterTypes = List.of();
        } else if (argumentTypes.size() == fields.size()) {
            parameterTypes = fields.stream().map(field -> field.type).toList();
            for (int index = 0; index < argumentTypes.size(); index++) {
                if (model.conversionCost(argumentTypes.get(index), parameterTypes.get(index))
                        == Integer.MAX_VALUE) {
                    throw new CodeGenerationException(constructorCall,
                            "Constructor argument " + (index + 1) + " of " + classInfo.name
                                    + " has type " + argumentTypes.get(index)
                                    + ", expected " + parameterTypes.get(index));
                }
            }
        } else {
            throw new CodeGenerationException(constructorCall,
                    "Type " + classInfo.name + " has constructors " + classInfo.name
                            + "() and " + classInfo.name + "(" + fields.size()
                            + " field value(s)); received " + argumentTypes.size() + " argument(s)");
        }

        emit("new " + JasminSyntax.className(classInfo.name));
        emit("dup");
        for (int index = 0; index < constructorCall.getArguments().size(); index++) {
            emitExpressionAs(constructorCall.getArguments().get(index), parameterTypes.get(index));
        }
        String descriptor = parameterTypes.stream()
                .map(JvmType::descriptor)
                .reduce("", String::concat);
        emit("invokespecial " + JasminSyntax.memberReference(classInfo.name, "<init>")
                + "(" + descriptor + ")V");
        return JvmType.reference(classInfo.name);
    }

    private void emitLoadLocation(Location location) {
        LocationPath path = resolveLocationPath(location);
        emitLoadRoot(path);
        for (ProgramModel.FieldInfo field : path.fields) {
            emit("getfield " + JasminSyntax.memberReference(field.owner, field.name)
                    + " " + field.type.descriptor());
        }
    }

    private void storeIntoLocation(Location location, ValueEmitter valueEmitter) {
        LocationPath path = resolveLocationPath(location);
        if (path.rootKind == RootKind.LOCAL && path.fields.isEmpty()) {
            valueEmitter.emit(path.rootLocal.type);
            emitLocalInstruction(path.rootLocal.type.storeOpcode(), path.rootLocal.slot);
            return;
        }
        if (path.fields.isEmpty()) {
            throw new CodeGenerationException(location, "Cannot assign to 'this'");
        }

        emitLoadRoot(path);
        for (int index = 0; index < path.fields.size() - 1; index++) {
            ProgramModel.FieldInfo field = path.fields.get(index);
            emit("getfield " + JasminSyntax.memberReference(field.owner, field.name)
                    + " " + field.type.descriptor());
        }
        ProgramModel.FieldInfo target = path.fields.get(path.fields.size() - 1);
        valueEmitter.emit(target.type);
        emit("putfield " + JasminSyntax.memberReference(target.owner, target.name)
                + " " + target.type.descriptor());
    }

    private LocationPath resolveLocationPath(Location location) {
        requireMethodContext(location);
        if (location instanceof MethodCallLoc methodCallLoc) {
            JvmType type = inferType(methodCallLoc.getMethodCall());
            throw new CodeGenerationException(methodCallLoc,
                    "Method call result of type " + type + " is not an assignable location");
        }
        if (location instanceof ThisLoc thisLoc) {
            if (thisLoc.getLoc() == null) {
                return new LocationPath(RootKind.THIS, null, new ArrayList<>(),
                        JvmType.reference(currentClass.name));
            }
            List<String> names = flattenLocationNames(thisLoc.getLoc());
            return resolveNamesFromThis(names, location);
        }

        List<String> names = flattenLocationNames(location);
        if (names.isEmpty()) {
            throw new CodeGenerationException(location, "Empty location");
        }

        String rootName = names.get(0);
        LocalVariable local = methodContext.resolve(rootName);
        if (local != null) {
            List<ProgramModel.FieldInfo> fields = resolveFieldChain(
                    local.type, names.subList(1, names.size()), location);
            JvmType valueType = fields.isEmpty()
                    ? local.type
                    : fields.get(fields.size() - 1).type;
            return new LocationPath(RootKind.LOCAL, local, fields, valueType);
        }
        return resolveNamesFromThis(names, location);
    }

    private LocationPath resolveNamesFromThis(List<String> names, Location source) {
        List<ProgramModel.FieldInfo> fields = resolveFieldChain(
                JvmType.reference(currentClass.name), names, source);
        JvmType valueType = fields.isEmpty()
                ? JvmType.reference(currentClass.name)
                : fields.get(fields.size() - 1).type;
        return new LocationPath(RootKind.THIS, null, fields, valueType);
    }

    private List<ProgramModel.FieldInfo> resolveFieldChain(
            JvmType rootType,
            List<String> names,
            Location source) {
        List<ProgramModel.FieldInfo> fields = new ArrayList<>();
        JvmType currentType = rootType;
        for (String name : names) {
            if (!currentType.isReference()) {
                throw new CodeGenerationException(source,
                        "Cannot access field '" + name + "' on primitive type " + currentType);
            }
            ProgramModel.FieldInfo field = model.resolveField(
                    currentType.className(), name, currentClass.name);
            fields.add(field);
            currentType = field.type;
        }
        return fields;
    }

    private List<String> flattenLocationNames(Location location) {
        List<String> names = new ArrayList<>();
        appendLocationNames(location, names);
        return names;
    }

    private void appendLocationNames(Location location, List<String> names) {
        if (location instanceof SimpleLoc simpleLoc) {
            names.add(simpleLoc.getId().getName());
            return;
        }
        if (location instanceof MemberLoc memberLoc) {
            names.add(memberLoc.getMemberName().getName());
            appendLocationNames(memberLoc.getLoc(), names);
            return;
        }
        if (location instanceof ThisLoc thisLoc) {
            if (thisLoc.getLoc() == null) {
                throw new CodeGenerationException(location,
                        "Unexpected 'this' in the middle of a member path");
            }
            appendLocationNames(thisLoc.getLoc(), names);
            return;
        }
        throw new CodeGenerationException(location,
                "Unsupported location form: " + location.getClass().getSimpleName());
    }

    private void emitLoadRoot(LocationPath path) {
        if (path.rootKind == RootKind.THIS) {
            emit("aload_0");
        } else {
            emitLocalInstruction(path.rootLocal.type.loadOpcode(), path.rootLocal.slot);
        }
    }

    private void emitScannerRead(JvmType targetType) {
        if (targetType.isReference() || targetType.isVoid()) {
            throw new CodeGenerationException(
                    "input supports int, float, double, char and bool; got " + targetType);
        }
        emit("getstatic " + JasminSyntax.memberReference(currentClass.name, "$scanner")
                + " Ljava/util/Scanner;");
        switch (targetType.kind()) {
            case INT -> emit("invokevirtual java/util/Scanner/nextInt()I");
            case FLOAT -> emit("invokevirtual java/util/Scanner/nextFloat()F");
            case DOUBLE -> emit("invokevirtual java/util/Scanner/nextDouble()D");
            case BOOL -> emit("invokevirtual java/util/Scanner/nextBoolean()Z");
            case CHAR -> {
                emit("invokevirtual java/util/Scanner/next()Ljava/lang/String;");
                emit("iconst_0");
                emit("invokevirtual java/lang/String/charAt(I)C");
            }
            default -> throw new IllegalStateException("Unexpected input type: " + targetType);
        }
    }

    private void emitConstant(Object value, Expression source) {
        JvmType type = typeOfConstant(value, source);
        switch (type.kind()) {
            case INT -> emit("ldc " + value);
            case FLOAT -> emit("ldc " + formatFloat(((Number) value).floatValue()));
            case DOUBLE -> emit("ldc2_w " + formatFloating(((Number) value).doubleValue()));
            case CHAR -> emit("ldc " + (int) ((Character) value));
            case BOOL -> emit("ldc " + ((Boolean) value ? 1 : 0));
            default -> throw new CodeGenerationException(source,
                    "Unsupported constant type: " + value.getClass().getSimpleName());
        }
    }

    private JvmType typeOfConstant(Object value, Expression source) {
        if (value instanceof Integer) {
            return JvmType.INT;
        }
        if (value instanceof Float) {
            return JvmType.FLOAT;
        }
        if (value instanceof Double) {
            return JvmType.DOUBLE;
        }
        if (value instanceof Character) {
            return JvmType.CHAR;
        }
        if (value instanceof Boolean) {
            return JvmType.BOOL;
        }
        throw new CodeGenerationException(source,
                "Unsupported constant value: " + value);
    }

    private void emitConversion(JvmType source, JvmType target) {
        if (source.equals(target) || (source == JvmType.CHAR && target == JvmType.INT)
                || (source.isReference() && target.isReference()
                && model.isSubtype(source, target))) {
            return;
        }
        if ((source == JvmType.INT || source == JvmType.CHAR) && target == JvmType.FLOAT) {
            emit("i2f");
            return;
        }
        if ((source == JvmType.INT || source == JvmType.CHAR) && target == JvmType.DOUBLE) {
            emit("i2d");
            return;
        }
        if (source == JvmType.FLOAT && target == JvmType.DOUBLE) {
            emit("f2d");
            return;
        }
        throw new CodeGenerationException("Unsupported JVM conversion from " + source + " to " + target);
    }

    private JvmType promoteNumeric(JvmType left, JvmType right) {
        if (left == JvmType.DOUBLE || right == JvmType.DOUBLE) {
            return JvmType.DOUBLE;
        }
        if (left == JvmType.FLOAT || right == JvmType.FLOAT) {
            return JvmType.FLOAT;
        }
        return JvmType.INT;
    }

    private boolean isComparison(BinaryOperator operator) {
        return switch (operator) {
            case LESS_THAN, GREATER_THAN, LESS_THAN_OR_EQUAL_TO,
                    GREATER_THAN_OR_EQUAL_TO, EQUALITY, INEQUALITY -> true;
            default -> false;
        };
    }

    private String integerComparisonOpcode(BinaryOperator operator) {
        return switch (operator) {
            case LESS_THAN -> "if_icmplt";
            case GREATER_THAN -> "if_icmpgt";
            case LESS_THAN_OR_EQUAL_TO -> "if_icmple";
            case GREATER_THAN_OR_EQUAL_TO -> "if_icmpge";
            case EQUALITY -> "if_icmpeq";
            case INEQUALITY -> "if_icmpne";
            default -> throw new IllegalArgumentException("Not a comparison: " + operator);
        };
    }

    private String singleValueComparisonOpcode(BinaryOperator operator) {
        return switch (operator) {
            case LESS_THAN -> "iflt";
            case GREATER_THAN -> "ifgt";
            case LESS_THAN_OR_EQUAL_TO -> "ifle";
            case GREATER_THAN_OR_EQUAL_TO -> "ifge";
            case EQUALITY -> "ifeq";
            case INEQUALITY -> "ifne";
            default -> throw new IllegalArgumentException("Not a comparison: " + operator);
        };
    }

    private String floatCompareOpcode(BinaryOperator operator) {
        return switch (operator) {
            case LESS_THAN, LESS_THAN_OR_EQUAL_TO -> "fcmpg";
            default -> "fcmpl";
        };
    }

    private String doubleCompareOpcode(BinaryOperator operator) {
        return switch (operator) {
            case LESS_THAN, LESS_THAN_OR_EQUAL_TO -> "dcmpg";
            default -> "dcmpl";
        };
    }

    private boolean definitelyReturns(Statement statement) {
        if (statement instanceof ReturnStmt) {
            return true;
        }
        if (statement instanceof Block block) {
            for (Statement child : block.getStatements()) {
                if (definitelyReturns(child)) {
                    return true;
                }
                if (definitelyTerminates(child)) {
                    return false;
                }
            }
            return false;
        }
        if (statement instanceof IfStmt ifStmt) {
            return ifStmt.getElseBranch() != null
                    && definitelyReturns(ifStmt.getThenBranch())
                    && definitelyReturns(ifStmt.getElseBranch());
        }
        return false;
    }

    /**
     * Reports whether control cannot continue to the statement that follows.
     * This is deliberately conservative; loops are not treated as terminating
     * because their conditions may be false at runtime.
     */
    private boolean definitelyTerminates(Statement statement) {
        if (statement instanceof ReturnStmt
                || statement instanceof BreakJump
                || statement instanceof ContinueJump) {
            return true;
        }
        if (statement instanceof Block block) {
            for (Statement child : block.getStatements()) {
                if (definitelyTerminates(child)) {
                    return true;
                }
            }
            return false;
        }
        if (statement instanceof IfStmt ifStmt) {
            return ifStmt.getElseBranch() != null
                    && definitelyTerminates(ifStmt.getThenBranch())
                    && definitelyTerminates(ifStmt.getElseBranch());
        }
        return false;
    }

    /**
     * Gives every control-flow substatement a lexical scope, including the
     * single-statement form accepted by the grammar. A nested Block will add
     * its own inner scope as well, which is harmless and keeps Block behavior
     * uniform regardless of where it appears.
     */
    private void visitScopedStatement(Statement statement) {
        requireMethodContext(statement);
        methodContext.pushScope();
        try {
            statement.accept(this);
        } finally {
            methodContext.popScope();
        }
    }

    private void validateValueType(JvmType type, main.ast.core.Node node, String subject) {
        if (type.isVoid()) {
            throw new CodeGenerationException(node, subject + " cannot have type void");
        }
    }

    private void validateKnownReference(JvmType type, main.ast.core.Node node) {
        if (type.isReference()) {
            try {
                model.requireClass(type.className());
            } catch (CodeGenerationException exception) {
                throw new CodeGenerationException(node, exception.getMessage());
            }
        }
    }

    private void requireMethodContext(main.ast.core.Node node) {
        if (methodContext == null) {
            throw new CodeGenerationException(node,
                    "This construct requires a method or constructor context");
        }
    }

    private String newLabel(String prefix) {
        return prefix + "_" + labelCounter++;
    }

    private void emitLimits() {
        emit(".limit stack " + JVM_LIMIT);
        emit(".limit locals " + JVM_LIMIT);
    }

    private void emit(String instruction) {
        output.append(INDENT).append(instruction).append('\n');
    }

    private void emitRaw(String line) {
        output.append(line).append('\n');
    }

    private void emitLabel(String label) {
        output.append(label).append(':').append('\n');
    }

    private void blankLine() {
        output.append('\n');
    }

    private void emitLocalInstruction(String opcode, int slot) {
        if (slot >= 0 && slot <= 3) {
            emit(opcode + "_" + slot);
        } else {
            emit(opcode + " " + slot);
        }
    }

    private void ensureSlotFits(int slot, JvmType type, String subject) {
        if (slot < 0 || slot + type.slotWidth() > JVM_LIMIT) {
            throw new CodeGenerationException(
                    subject + " exceeds the configured local-variable limit " + JVM_LIMIT);
        }
    }

    private String includeFieldName(String includedClass) {
        return "$include$" + includedClass.replace('/', '$');
    }

    private String formatFloating(double value) {
        if (!Double.isFinite(value)) {
            throw new CodeGenerationException("Non-finite floating-point constants are not supported");
        }
        String text = Double.toString(value).toLowerCase(Locale.ROOT);
        if (!text.contains(".") && !text.contains("e")) {
            text += ".0";
        }
        return text;
    }

    private String formatFloat(float value) {
        if (!Float.isFinite(value)) {
            throw new CodeGenerationException("Non-finite floating-point constants are not supported");
        }
        String text = Float.toString(value).toLowerCase(Locale.ROOT);
        if (!text.contains(".") && !text.contains("e")) {
            text += ".0";
        }
        return text;
    }

    private final class MethodContext {
        private final JvmType returnType;
        private final Deque<Map<String, LocalVariable>> scopes = new ArrayDeque<>();
        private int nextSlot = 1;

        MethodContext(JvmType returnType) {
            this.returnType = returnType;
        }


        void pushScope() {
            scopes.push(new LinkedHashMap<>());
        }

        void popScope() {
            scopes.pop();
        }

        LocalVariable declare(String name, JvmType type, main.ast.core.Node source) {
            if (scopes.isEmpty()) {
                throw new IllegalStateException("No active local scope");
            }
            Map<String, LocalVariable> scope = scopes.peek();
            if (scope.containsKey(name)) {
                throw new CodeGenerationException(source,
                        "Duplicate local variable '" + name + "' in the same scope");
            }
            int slot = slotOf(name, type);
            LocalVariable variable = new LocalVariable(name, type, slot);
            scope.put(name, variable);
            return variable;
        }

        private int slotOf(String name, JvmType type) {
            int slot = nextSlot;
            nextSlot += type.slotWidth();
            if (nextSlot > JVM_LIMIT) {
                throw new CodeGenerationException(
                        "Method local-variable slots exceed the configured limit " + JVM_LIMIT
                                + " while allocating '" + name + "'");
            }
            return slot;
        }

        LocalVariable resolve(String name) {
            for (Map<String, LocalVariable> scope : scopes) {
                LocalVariable variable = scope.get(name);
                if (variable != null) {
                    return variable;
                }
            }
            return null;
        }
    }

    private MethodContext constructorContext() {
        return new MethodContext(JvmType.VOID);
    }

    private record GeneratedUnit(String fileName, String content) {}

    private record LocalVariable(String name, JvmType type, int slot) {}

    private enum RootKind { THIS, LOCAL }

    private record LocationPath(
            RootKind rootKind,
            LocalVariable rootLocal,
            List<ProgramModel.FieldInfo> fields,
            JvmType valueType) {
        LocationPath {
            fields = List.copyOf(fields);
        }
    }

    private record LoopLabels(String breakLabel, String continueLabel) {}

    private record ResolvedCall(String receiverClass, ProgramModel.ResolvedMethod resolved) {}

    @FunctionalInterface
    private interface ValueEmitter {
        void emit(JvmType targetType);
    }
}
