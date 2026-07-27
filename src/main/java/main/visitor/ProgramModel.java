package main.visitor;

import main.ast.core.Program;
import main.ast.declarations.Member;
import main.ast.declarations.Method;
import main.ast.declarations.MethodDecl;
import main.ast.declarations.ModuleDecl;
import main.ast.declarations.StructDecl;
import main.ast.declarations.TopLevelDecl;
import main.ast.declarations.Var;
import main.ast.declarations.VarDecl;
import main.ast.types.AccessModifier;
import main.ast.types.Identifier;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Immutable-enough symbol model used by the code generator.
 *
 * <p>The project template does not carry a symbol table or resolved expression
 * types. This model indexes classes, fields, methods and include relationships
 * before bytecode emission starts.</p>
 */
final class ProgramModel {
    static final String OBJECT_CLASS = "java/lang/Object";

    private final LinkedHashMap<String, ClassInfo> classes = new LinkedHashMap<>();
    private final Map<String, VisitState> includeVisitState = new HashMap<>();

    ProgramModel(Program program) {
        Objects.requireNonNull(program, "program");
        indexTopLevelDeclarations(program);
        if (classes.isEmpty()) {
            throw new CodeGenerationException("Program contains no module or struct declarations");
        }
        indexMembers();
        validateAndBuildIncludeViews();
    }

    Collection<ClassInfo> classes() {
        return classes.values();
    }

    ClassInfo requireClass(String name) {
        ClassInfo info = classes.get(normalize(name));
        if (info == null) {
            throw new CodeGenerationException("Unknown user-defined type: " + name);
        }
        return info;
    }

    Optional<ClassInfo> findClass(String name) {
        return Optional.ofNullable(classes.get(normalize(name)));
    }

    boolean isSubtype(JvmType source, JvmType target) {
        if (!source.isReference() || !target.isReference()) {
            return false;
        }
        if (source.equals(target)) {
            return true;
        }
        if (OBJECT_CLASS.equals(target.className())) {
            return true;
        }
        ClassInfo current = classes.get(source.className());
        Set<String> visited = new HashSet<>();
        while (current != null && visited.add(current.name)) {
            if (current.superName.equals(target.className())) {
                return true;
            }
            current = classes.get(current.superName);
        }
        return false;
    }

    int conversionCost(JvmType source, JvmType target) {
        if (source.equals(target)) {
            return 0;
        }
        if (source == JvmType.CHAR && target == JvmType.INT) {
            return 1;
        }
        if ((source == JvmType.INT || source == JvmType.CHAR) && target == JvmType.FLOAT) {
            return source == JvmType.INT ? 1 : 2;
        }
        if ((source == JvmType.INT || source == JvmType.CHAR) && target == JvmType.DOUBLE) {
            return source == JvmType.INT ? 2 : 3;
        }
        if (source == JvmType.FLOAT && target == JvmType.DOUBLE) {
            return 1;
        }
        if (source.isReference() && target.isReference()) {
            return referenceConversionDistance(source, target);
        }
        return Integer.MAX_VALUE;
    }

    /**
     * Returns the number of superclass hops required for a reference widening
     * conversion. Using the actual distance makes overload resolution choose
     * the most specific compatible reference parameter.
     */
    private int referenceConversionDistance(JvmType source, JvmType target) {
        if (!isSubtype(source, target)) {
            return Integer.MAX_VALUE;
        }
        if (source.equals(target)) {
            return 0;
        }

        int distance = 0;
        String currentName = source.className();
        Set<String> visited = new HashSet<>();
        while (visited.add(currentName)) {
            if (currentName.equals(target.className())) {
                return distance;
            }
            if (OBJECT_CLASS.equals(currentName)) {
                break;
            }
            ClassInfo current = classes.get(currentName);
            String superName = current == null ? OBJECT_CLASS : current.superName;
            distance++;
            currentName = superName;
        }
        return Integer.MAX_VALUE;
    }

    FieldInfo resolveField(String receiverClass, String fieldName, String callerClass) {
        ClassInfo receiver = requireClass(receiverClass);
        ClassInfo current = receiver;
        Set<String> visited = new HashSet<>();
        while (current != null && visited.add(current.name)) {
            FieldInfo field = current.fields.get(fieldName);
            if (field != null) {
                if (field.access == AccessModifier.PRIVATE && !field.owner.equals(callerClass)) {
                    throw new CodeGenerationException(
                            "Field '" + fieldName + "' of " + field.owner + " is private");
                }
                return field;
            }
            current = classes.get(current.superName);
        }

        List<String> extraOwners = findExtraIncludeFieldOwners(receiver, fieldName);
        if (!extraOwners.isEmpty()) {
            throw new CodeGenerationException(
                    "Field '" + fieldName + "' belongs to non-primary included module(s) "
                            + extraOwners + ". Multiple includes are implemented through method delegation; "
                            + "access such state through public methods.");
        }
        throw new CodeGenerationException(
                "Unknown field '" + fieldName + "' on type " + receiverClass);
    }

    ResolvedMethod resolveMethod(
            String receiverClass,
            String methodName,
            List<JvmType> argumentTypes,
            String callerClass) {
        ClassInfo receiver = requireClass(receiverClass);
        List<MethodInfo> candidates = receiver.availableMethods.values().stream()
                .filter(method -> method.name.equals(methodName))
                .filter(method -> method.parameterTypes.size() == argumentTypes.size())
                .filter(method -> method.access != AccessModifier.PRIVATE || method.owner.equals(callerClass))
                .toList();

        MethodInfo best = null;
        int bestCost = Integer.MAX_VALUE;
        boolean ambiguous = false;
        for (MethodInfo candidate : candidates) {
            int totalCost = 0;
            boolean compatible = true;
            for (int index = 0; index < argumentTypes.size(); index++) {
                int cost = conversionCost(argumentTypes.get(index), candidate.parameterTypes.get(index));
                if (cost == Integer.MAX_VALUE) {
                    compatible = false;
                    break;
                }
                totalCost += cost;
            }
            if (!compatible) {
                continue;
            }
            if (totalCost < bestCost) {
                best = candidate;
                bestCost = totalCost;
                ambiguous = false;
            } else if (totalCost == bestCost) {
                ambiguous = true;
            }
        }

        if (best == null) {
            String args = argumentTypes.stream().map(Object::toString).collect(Collectors.joining(", "));
            throw new CodeGenerationException(
                    "No compatible method " + receiverClass + "." + methodName + "(" + args + ")");
        }
        if (ambiguous) {
            throw new CodeGenerationException(
                    "Ambiguous overload for " + receiverClass + "." + methodName
                            + " with argument types " + argumentTypes);
        }
        return new ResolvedMethod(receiver.name, best);
    }

    private void indexTopLevelDeclarations(Program program) {
        for (TopLevelDecl declaration : program.getTopLevelDeclarations()) {
            ClassInfo classInfo;
            if (declaration instanceof ModuleDecl moduleDecl) {
                main.ast.declarations.Module module = moduleDecl.getModule();
                String name = normalize(module.getName().getName());
                List<String> includes = module.getIncludes().stream()
                        .map(Identifier::getName)
                        .map(ProgramModel::normalize)
                        .toList();
                if (new HashSet<>(includes).size() != includes.size()) {
                    throw new CodeGenerationException(module,
                            "Duplicate module name in includes list of " + name);
                }
                classInfo = ClassInfo.forModule(name, module, includes);
            } else if (declaration instanceof StructDecl structDecl) {
                main.ast.declarations.Struct struct = structDecl.getStruct();
                String name = normalize(struct.getName().getName());
                classInfo = ClassInfo.forStruct(name, struct);
            } else {
                throw new CodeGenerationException(declaration,
                        "Unsupported top-level declaration: " + declaration.getClass().getSimpleName());
            }

            if (classes.putIfAbsent(classInfo.name, classInfo) != null) {
                throw new CodeGenerationException(declaration,
                        "Duplicate module/struct name: " + classInfo.name);
            }
        }
    }

    private void indexMembers() {
        for (ClassInfo classInfo : classes.values()) {
            List<Member> members = classInfo.members();
            for (Member member : members) {
                AccessModifier access = member.getAccessModifier() == null
                        ? AccessModifier.PUBLIC
                        : member.getAccessModifier();
                if (member instanceof VarDecl varDecl) {
                    Var variable = varDecl.getVar();
                    String fieldName = variable.getName().getName();
                    JvmType fieldType = typeOf(variable);
                    validateKnownReference(fieldType, variable);
                    FieldInfo fieldInfo = new FieldInfo(
                            classInfo.name, fieldName, fieldType, access, variable);
                    if (fieldType.isVoid()) {
                        throw new CodeGenerationException(variable,
                                "Field '" + fieldName + "' cannot have type void");
                    }
                    if (classInfo.fields.putIfAbsent(fieldName, fieldInfo) != null) {
                        throw new CodeGenerationException(variable,
                                "Duplicate field '" + fieldName + "' in " + classInfo.name);
                    }
                } else if (member instanceof MethodDecl methodDecl) {
                    Method method = methodDecl.getMethod();
                    MethodInfo methodInfo = MethodInfo.fromAst(classInfo.name, access, method);
                    validateKnownReference(methodInfo.returnType, method);
                    for (int parameterIndex = 0; parameterIndex < methodInfo.parameterTypes.size(); parameterIndex++) {
                        JvmType parameterType = methodInfo.parameterTypes.get(parameterIndex);
                        if (parameterType.isVoid()) {
                            throw new CodeGenerationException(method.getParameters().get(parameterIndex),
                                    "Method parameter cannot have type void");
                        }
                        validateKnownReference(parameterType, method.getParameters().get(parameterIndex));
                    }
                    if (classInfo.ownMethodBySignature.putIfAbsent(methodInfo.signature(), methodInfo) != null) {
                        throw new CodeGenerationException(method,
                                "Duplicate method signature " + methodInfo.signature()
                                        + " in " + classInfo.name);
                    }
                    classInfo.ownMethods.add(methodInfo);
                } else {
                    throw new CodeGenerationException(member,
                            "Unsupported class member: " + member.getClass().getSimpleName());
                }
            }
        }
    }

    private void validateAndBuildIncludeViews() {
        for (ClassInfo classInfo : classes.values()) {
            buildIncludeView(classInfo, new ArrayDeque<>());
        }
    }

    private void buildIncludeView(ClassInfo classInfo, Deque<String> path) {
        VisitState state = includeVisitState.getOrDefault(classInfo.name, VisitState.NOT_VISITED);
        if (state == VisitState.DONE) {
            return;
        }
        if (state == VisitState.VISITING) {
            String cycle = String.join(" -> ", path) + " -> " + classInfo.name;
            throw new CodeGenerationException("Cyclic module includes: " + cycle);
        }

        includeVisitState.put(classInfo.name, VisitState.VISITING);
        path.addLast(classInfo.name);

        if (!classInfo.includes.isEmpty()) {
            for (String includeName : classInfo.includes) {
                ClassInfo included = classes.get(includeName);
                if (included == null) {
                    throw new CodeGenerationException(classInfo.astNode(),
                            "Included module does not exist: " + includeName);
                }
                if (!included.module) {
                    throw new CodeGenerationException(classInfo.astNode(),
                            "Only modules may be included; '" + includeName + "' is a struct");
                }
                buildIncludeView(included, path);
            }
            classInfo.superName = classInfo.includes.get(0);
            if (classInfo.includes.size() > 1) {
                classInfo.extraIncludes.addAll(classInfo.includes.subList(1, classInfo.includes.size()));
            }
        }

        classInfo.availableMethods.clear();
        for (MethodInfo ownMethod : classInfo.ownMethods) {
            classInfo.availableMethods.put(ownMethod.signature(), ownMethod);
        }

        ClassInfo superClass = classes.get(classInfo.superName);
        if (superClass != null) {
            for (MethodInfo inherited : superClass.availableMethods.values()) {
                if (inherited.access == AccessModifier.PUBLIC) {
                    MethodInfo overriding = classInfo.ownMethodBySignature.get(inherited.signature());
                    if (overriding != null) {
                        validateOverride(classInfo, overriding, inherited);
                    } else {
                        classInfo.availableMethods.put(inherited.signature(), inherited);
                    }
                }
            }
        }

        for (String extraIncludeName : classInfo.extraIncludes) {
            ClassInfo included = requireClass(extraIncludeName);
            for (MethodInfo includedMethod : included.availableMethods.values()) {
                if (includedMethod.access != AccessModifier.PUBLIC) {
                    continue;
                }
                MethodSignature signature = includedMethod.signature();
                MethodInfo existing = classInfo.availableMethods.get(signature);
                if (existing == null) {
                    BridgeInfo bridge = new BridgeInfo(classInfo.name, extraIncludeName, includedMethod);
                    classInfo.bridges.add(bridge);
                    classInfo.availableMethods.put(signature, bridge.exposedMethod);
                } else if (existing.syntheticBridge && !existing.bridgeTargetClass.equals(extraIncludeName)) {
                    throw new CodeGenerationException(classInfo.astNode(),
                            "Ambiguous method '" + signature + "' inherited from extra includes '"
                                    + existing.bridgeTargetClass + "' and '" + extraIncludeName
                                    + "'. Declare the method explicitly in " + classInfo.name + " to resolve it.");
                }
            }
        }

        path.removeLast();
        includeVisitState.put(classInfo.name, VisitState.DONE);
    }

    private void validateOverride(
            ClassInfo owner,
            MethodInfo overriding,
            MethodInfo inherited) {
        if (overriding.access != AccessModifier.PUBLIC) {
            throw new CodeGenerationException(overriding.source,
                    "Method " + owner.name + "." + overriding.signature()
                            + " cannot reduce the visibility of inherited public method from "
                            + inherited.owner);
        }
        if (!overriding.returnType.equals(inherited.returnType)) {
            throw new CodeGenerationException(overriding.source,
                    "Method " + owner.name + "." + overriding.signature()
                            + " must keep inherited return type " + inherited.returnType
                            + "; found " + overriding.returnType);
        }
    }

    private List<String> findExtraIncludeFieldOwners(ClassInfo receiver, String fieldName) {
        List<String> owners = new ArrayList<>();
        for (String includeName : receiver.extraIncludes) {
            ClassInfo included = requireClass(includeName);
            try {
                FieldInfo field = resolveField(included.name, fieldName, receiver.name);
                if (field.access == AccessModifier.PUBLIC) {
                    owners.add(includeName);
                }
            } catch (CodeGenerationException ignored) {
                // Not found or inaccessible in this included module.
            }
        }
        return owners;
    }

    private void validateKnownReference(JvmType type, main.ast.core.Node node) {
        if (type.isReference() && !classes.containsKey(type.className())) {
            throw new CodeGenerationException(node,
                    "Unknown user-defined type: " + type.className());
        }
    }

    static JvmType typeOf(Var variable) {
        if (variable.getType() != null) {
            return JvmType.fromAst(variable.getType());
        }
        if (variable.getConstructorCall() != null) {
            return JvmType.reference(variable.getConstructorCall().getName().getName());
        }
        throw new CodeGenerationException(variable,
                "Variable '" + variable.getName().getName() + "' has no type");
    }

    private static String normalize(String name) {
        return name.replace('.', '/');
    }

    private enum VisitState { NOT_VISITED, VISITING, DONE }

    static final class ClassInfo {
        final String name;
        final boolean module;
        final main.ast.core.Node node;
        final List<String> includes;
        final List<String> extraIncludes = new ArrayList<>();
        final LinkedHashMap<String, FieldInfo> fields = new LinkedHashMap<>();
        final List<MethodInfo> ownMethods = new ArrayList<>();
        final LinkedHashMap<MethodSignature, MethodInfo> ownMethodBySignature = new LinkedHashMap<>();
        final LinkedHashMap<MethodSignature, MethodInfo> availableMethods = new LinkedHashMap<>();
        final List<BridgeInfo> bridges = new ArrayList<>();
        String superName = OBJECT_CLASS;

        private ClassInfo(
                String name,
                boolean module,
                main.ast.core.Node node,
                List<String> includes) {
            this.name = name;
            this.module = module;
            this.node = node;
            this.includes = new ArrayList<>(includes);
        }

        static ClassInfo forModule(
                String name,
                main.ast.declarations.Module module,
                List<String> includes) {
            return new ClassInfo(name, true, module, includes);
        }

        static ClassInfo forStruct(String name, main.ast.declarations.Struct struct) {
            return new ClassInfo(name, false, struct, List.of());
        }

        List<Member> members() {
            if (node instanceof main.ast.declarations.Module moduleNode) {
                return moduleNode.getMembers();
            }
            return ((main.ast.declarations.Struct) node).getMembers();
        }

        MethodInfo methodForNode(Method method) {
            return ownMethods.stream()
                    .filter(info -> info.source == method)
                    .findFirst()
                    .orElseThrow(() -> new CodeGenerationException(method,
                            "Internal error: method was not indexed"));
        }

        main.ast.core.Node astNode() {
            return node;
        }
    }

    static final class FieldInfo {
        final String owner;
        final String name;
        final JvmType type;
        final AccessModifier access;
        final Var source;

        FieldInfo(String owner, String name, JvmType type, AccessModifier access, Var source) {
            this.owner = owner;
            this.name = name;
            this.type = type;
            this.access = access;
            this.source = source;
        }
    }

    static final class MethodInfo {
        final String owner;
        final String name;
        final JvmType returnType;
        final List<JvmType> parameterTypes;
        final AccessModifier access;
        final Method source;
        final boolean syntheticBridge;
        final String bridgeTargetClass;

        MethodInfo(
                String owner,
                String name,
                JvmType returnType,
                List<JvmType> parameterTypes,
                AccessModifier access,
                Method source,
                boolean syntheticBridge,
                String bridgeTargetClass) {
            this.owner = owner;
            this.name = name;
            this.returnType = returnType;
            this.parameterTypes = List.copyOf(parameterTypes);
            this.access = access;
            this.source = source;
            this.syntheticBridge = syntheticBridge;
            this.bridgeTargetClass = bridgeTargetClass;
        }

        static MethodInfo fromAst(String owner, AccessModifier access, Method method) {
            List<JvmType> parameters = method.getParameters().stream()
                    .map(parameter -> JvmType.fromAst(parameter.getType()))
                    .toList();
            return new MethodInfo(
                    owner,
                    method.getName().getName(),
                    JvmType.fromAst(method.getReturnType()),
                    parameters,
                    access,
                    method,
                    false,
                    null);
        }

        MethodSignature signature() {
            return new MethodSignature(name, parameterTypes);
        }

        String descriptor() {
            String parameters = parameterTypes.stream()
                    .map(JvmType::descriptor)
                    .collect(Collectors.joining());
            return "(" + parameters + ")" + returnType.descriptor();
        }
    }

    static final class BridgeInfo {
        final String owner;
        final String targetInclude;
        final MethodInfo targetMethod;
        final MethodInfo exposedMethod;

        BridgeInfo(String owner, String targetInclude, MethodInfo targetMethod) {
            this.owner = owner;
            this.targetInclude = targetInclude;
            this.targetMethod = targetMethod;
            this.exposedMethod = new MethodInfo(
                    owner,
                    targetMethod.name,
                    targetMethod.returnType,
                    targetMethod.parameterTypes,
                    AccessModifier.PUBLIC,
                    null,
                    true,
                    targetInclude);
        }

        String fieldName() {
            return "$include$" + targetInclude.replace('/', '$');
        }
    }

    record MethodSignature(String name, List<JvmType> parameterTypes) {
        MethodSignature {
            parameterTypes = List.copyOf(parameterTypes);
        }

        @Override
        public String toString() {
            return name + parameterTypes.stream()
                    .map(JvmType::descriptor)
                    .collect(Collectors.joining("", "(", ")"));
        }
    }

    record ResolvedMethod(String invocationOwner, MethodInfo method) {}
}
