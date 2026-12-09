package app.creator.patches;

import app.morphe.patcher.extensions.InstructionExtensions;
import app.morphe.patcher.patch.AppTarget;
import app.morphe.patcher.patch.Compatibility;
import app.morphe.patcher.patch.FormFactor;
import app.morphe.patcher.patch.Option;
import app.morphe.patcher.patch.OptionKt;
import app.morphe.patcher.patch.Patch;
import app.morphe.patcher.patch.PatchDefinition;
import app.morphe.patcher.patch.PatchException;
import app.morphe.patcher.patch.PatchFunctionsKt;
import app.morphe.patcher.patch.PatchKt;
import app.morphe.patcher.patch.SupportedAbi;
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass;
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod;
import app.morphe.patcher.util.smali.ExternalLabel;
import com.android.tools.smali.dexlib2.AccessFlags;
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Field;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.FieldReference;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import com.android.tools.smali.dexlib2.iface.reference.TypeReference;
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod;
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter;
import kotlin.Unit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Changes the default value of Morphe in-app settings.
 * <p>
 * Every Morphe setting passes its default value through the constructor of
 * {@code app.morphe.extension.shared.settings.Setting}. This patch adds code at the start of that
 * constructor which swaps in the configured value for the configured keys. A setting the user has
 * already changed on the device keeps its saved value; "reset to default" uses the new default.
 * <p>
 * The keys are the setting keys of the Morphe extension, such as {@code morphe_header_logo}
 * (see Settings.java of the Morphe patches). Each key is looked up in the patched app, so a
 * misspelled key or an invalid value fails the build instead of being ignored.
 */
@SuppressWarnings("unused")
public final class DefaultSettingsPatch {
    private static final Logger LOG = Logger.getLogger(DefaultSettingsPatch.class.getName());

    private static final String SETTING = "Lapp/morphe/extension/shared/settings/Setting;";
    private static final String EXTENSION_PREFIX = "Lapp/morphe/extension/";
    private static final String HELPER_NAME = "creatorDefaultValue";

    private enum Kind { BOOLEAN, INTEGER, LONG, FLOAT, STRING, ENUM }

    private static final Map<String, Kind> KINDS = Map.of(
            "Lapp/morphe/extension/shared/settings/BooleanSetting;", Kind.BOOLEAN,
            "Lapp/morphe/extension/shared/settings/IntegerSetting;", Kind.INTEGER,
            "Lapp/morphe/extension/shared/settings/LongSetting;", Kind.LONG,
            "Lapp/morphe/extension/shared/settings/FloatSetting;", Kind.FLOAT,
            "Lapp/morphe/extension/shared/settings/StringSetting;", Kind.STRING,
            "Lapp/morphe/extension/shared/settings/EnumSetting;", Kind.ENUM
    );

    /** A setting declaration found in the app: its type and, for an enum setting, the enum class. */
    private record Declaration(Kind kind, String enumType) {}

    public static final Patch defaultSettingsPatch = PatchKt.patch(
            "Default settings",
            "Changes the default value of Morphe settings, for example the header logo.",
            true,
            (PatchDefinition patch) -> {
                patch.compatibleWith(app("com.google.android.youtube", "YouTube"),
                        app("com.google.android.apps.youtube.music", "YouTube Music"));

                Option<String> inline = OptionKt.stringOption(patch, "defaults", null, null,
                        "Defaults",
                        "Setting defaults as key=value pairs separated by ';' or new lines, "
                                + "e.g. morphe_header_logo=PREMIUM",
                        false, (option, value) -> true);
                Option<String> file = OptionKt.stringOption(patch, "defaultsFile", null, null,
                        "Defaults file",
                        "Path to a text file with one key=value setting default per line ('#' starts a comment).",
                        false, (option, value) -> true);

                // finalize runs after every patch has executed, so the Morphe extension
                // (which contains the Setting classes) is part of the app by then.
                patch.finalize(() -> {
                    apply(readDefaults(inline.getValue(), file.getValue()));
                    return Unit.INSTANCE;
                });
                return Unit.INSTANCE;
            });

    /** Any version of the app. */
    private static Compatibility app(String packageName, String name) {
        return new Compatibility(packageName, name, null, null, (Integer) null, null,
                List.of(new AppTarget(null, (Map<SupportedAbi, Integer>) null, false, null, null)),
                FormFactor.MOBILE);
    }

    private static Map<String, String> readDefaults(String inline, String file) {
        StringBuilder text = new StringBuilder();
        if (file != null && !file.isBlank()) {
            try {
                text.append(Files.readString(Path.of(file), StandardCharsets.UTF_8)).append('\n');
            } catch (IOException e) {
                throw fail("Cannot read the defaults file " + file, e);
            }
        }
        if (inline != null) text.append(inline.replace(';', '\n'));

        Map<String, String> defaults = new LinkedHashMap<>();
        for (String line : text.toString().split("\n")) {
            line = line.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int eq = line.indexOf('=');
            if (eq <= 0) throw fail("Not a key=value setting default: " + line, null);
            defaults.put(line.substring(0, eq).strip(), line.substring(eq + 1).strip());
        }
        return defaults;
    }

    private static void apply(Map<String, String> entries) {
        // "?key = value": optional, skipped if the app has no such setting (instead of failing the build)
        Map<String, String> defaults = new LinkedHashMap<>();
        Set<String> optional = new HashSet<>();
        for (Map.Entry<String, String> entry : entries.entrySet()) {
            String key = entry.getKey();
            if (key.startsWith("?")) {
                key = key.substring(1).strip();
                optional.add(key);
            }
            defaults.put(key, entry.getValue());
        }

        Map<String, Declaration> declarations = findDeclarations(defaults.keySet());
        List<String> problems = new ArrayList<>();
        for (String key : new ArrayList<>(defaults.keySet())) {
            if (declarations.containsKey(key)) continue;
            if (optional.contains(key)) {
                LOG.info("Default settings: skipped optional " + key + " (no Morphe setting with this key in this app)");
                defaults.remove(key);
            } else {
                problems.add(key + ": no Morphe setting with this key in this app");
            }
        }
        if (problems.isEmpty() && defaults.isEmpty()) {
            LOG.info("Default settings: nothing to change");
            return;
        }

        StringBuilder smali = new StringBuilder();
        int label = 0;
        for (Map.Entry<String, String> entry : defaults.entrySet()) {
            Declaration declaration = declarations.get(entry.getKey());
            if (declaration == null) continue;
            String value;
            try {
                value = valueSmali(declaration, entry.getValue());
            } catch (IllegalArgumentException e) {
                problems.add(entry.getKey() + ": " + e.getMessage());
                continue;
            }
            smali.append("const-string v0, \"").append(escape(entry.getKey())).append("\"\n")
                    .append("invoke-virtual {p0, v0}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z\n")
                    .append("move-result v0\n")
                    .append("if-eqz v0, :skip_").append(label).append('\n')
                    .append(value)
                    .append(":skip_").append(label).append('\n');
            label++;
        }
        if (!problems.isEmpty()) {
            throw fail("Invalid setting defaults:\n  " + String.join("\n  ", problems), null);
        }

        smali.append("return-object p1\n");

        // The constructor has no free registers, so the code goes into a new static method
        // Setting.creatorDefaultValue(String key, Object defaultValue): Object, with registers of its own.
        MutableClass setting = settingClass();
        MutableMethod helper = new MutableMethod(new ImmutableMethod(
                SETTING, HELPER_NAME,
                List.of(new ImmutableMethodParameter("Ljava/lang/String;", Set.of(), null),
                        new ImmutableMethodParameter("Ljava/lang/Object;", Set.of(), null)),
                "Ljava/lang/Object;",
                AccessFlags.PRIVATE.getValue() | AccessFlags.STATIC.getValue(),
                Set.of(), Set.of(),
                new MutableMethodImplementation(4)));
        setting.getMethods().add(helper);
        InstructionExtensions.INSTANCE.addInstructionsWithLabels(helper, 0, smali.toString(), new ExternalLabel[0]);

        InstructionExtensions.INSTANCE.addInstructions(settingConstructor(setting), 0,
                "invoke-static {p1, p2}, " + SETTING + "->" + HELPER_NAME
                        + "(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;\n"
                        + "move-result-object p2\n");
        LOG.info("Default settings: changed " + defaults);
    }

    private static MutableClass settingClass() {
        MutableClass setting = PatchFunctionsKt.mutableClassDefByOrNull(SETTING);
        if (setting == null) {
            throw fail("The app has no Morphe settings, apply the Morphe patches bundle too", null);
        }
        return setting;
    }

    /** The Setting constructor every other one delegates to: the one that sets the default value. */
    private static MutableMethod settingConstructor(MutableClass setting) {
        for (MutableMethod method : setting.getMethods()) {
            if (!method.getName().equals("<init>") || method.getImplementation() == null
                    || method.getParameterTypes().size() < 2
                    || !method.getParameterTypes().get(0).toString().equals("Ljava/lang/String;")) continue;
            for (Instruction instruction : method.getImplementation().getInstructions()) {
                if (instruction.getOpcode() == Opcode.IPUT_OBJECT
                        && ((FieldReference) ((ReferenceInstruction) instruction).getReference()).getName().equals("defaultValue")) {
                    return method; // p0 = this, p1 = key, p2 = default value
                }
            }
        }
        throw fail("Cannot find the Setting constructor that sets the default value", null);
    }

    /**
     * Finds how each key is declared in the static initializers of the extension classes: a call to
     * the constructor of a Setting class, {@code invoke-direct {this, key, default, ...}, LXxxSetting;-><init>},
     * whose key register was loaded by {@code const-string} and, for an enum setting, whose default
     * register was loaded by {@code sget-object} of the enum constant. The compiler may load the
     * arguments in any order, so the registers are traced back from the constructor call.
     */
    private static Map<String, Declaration> findDeclarations(Set<String> keys) {
        Map<String, Declaration> found = new LinkedHashMap<>();
        PatchFunctionsKt.classDefForEach((ClassDef classDef) -> {
            if (!classDef.getType().startsWith(EXTENSION_PREFIX)) return Unit.INSTANCE;
            for (Method method : classDef.getMethods()) {
                if (!method.getName().equals("<clinit>") || method.getImplementation() == null) continue;
                List<Instruction> instructions = new ArrayList<>();
                method.getImplementation().getInstructions().forEach(instructions::add);
                for (int i = 0; i < instructions.size(); i++) {
                    Instruction instruction = instructions.get(i);
                    Opcode opcode = instruction.getOpcode();
                    if (opcode != Opcode.INVOKE_DIRECT && opcode != Opcode.INVOKE_DIRECT_RANGE) continue;
                    MethodReference constructor = (MethodReference) ((ReferenceInstruction) instruction).getReference();
                    if (!constructor.getName().equals("<init>") || constructor.getParameterTypes().size() < 2
                            || !constructor.getParameterTypes().get(0).toString().equals("Ljava/lang/String;")) continue;
                    Kind kind = kindOf(constructor.getDefiningClass());
                    if (kind == null) continue;

                    int keyRegister, defaultRegister;
                    if (instruction instanceof FiveRegisterInstruction five) {
                        keyRegister = five.getRegisterD();
                        defaultRegister = five.getRegisterE();
                    } else {
                        int start = ((RegisterRangeInstruction) instruction).getStartRegister();
                        keyRegister = start + 1;
                        defaultRegister = start + 2;
                    }
                    Instruction keyLoad = lastWrite(instructions, i, keyRegister);
                    if (keyLoad == null || (keyLoad.getOpcode() != Opcode.CONST_STRING
                            && keyLoad.getOpcode() != Opcode.CONST_STRING_JUMBO)) continue;
                    String key = ((StringReference) ((ReferenceInstruction) keyLoad).getReference()).getString();
                    if (!keys.contains(key) || found.containsKey(key)) continue;

                    String enumType = kind == Kind.ENUM ? enumTypeOf(instructions, i, defaultRegister) : null;
                    found.put(key, new Declaration(kind, enumType));
                }
            }
            return Unit.INSTANCE;
        });
        return found;
    }

    /**
     * The enum type of the default value in register at the constructor call at index: from
     * {@code sget-object} of an enum constant, {@code check-cast}, or the return type of a method
     * call such as {@code invoke-static {}, LFoo;->getDefaultStyle()LStyle;} + {@code move-result-object}.
     */
    private static String enumTypeOf(List<Instruction> instructions, int index, int register) {
        int load = lastWriteIndex(instructions, index, register);
        if (load < 0) return null;
        Instruction instruction = instructions.get(load);
        switch (instruction.getOpcode()) {
            case SGET_OBJECT:
                return ((FieldReference) ((ReferenceInstruction) instruction).getReference()).getType();
            case CHECK_CAST:
                return ((TypeReference) ((ReferenceInstruction) instruction).getReference()).getType();
            case MOVE_RESULT_OBJECT:
                if (load > 0 && instructions.get(load - 1) instanceof ReferenceInstruction call
                        && call.getReference() instanceof MethodReference method) {
                    return method.getReturnType();
                }
                return null;
            default:
                return null;
        }
    }

    /** The last instruction before index that writes register, or null. */
    private static Instruction lastWrite(List<Instruction> instructions, int index, int register) {
        int i = lastWriteIndex(instructions, index, register);
        return i < 0 ? null : instructions.get(i);
    }

    private static int lastWriteIndex(List<Instruction> instructions, int index, int register) {
        for (int i = index - 1; i >= 0; i--) {
            Instruction instruction = instructions.get(i);
            if (instruction.getOpcode().setsRegister() && instruction instanceof OneRegisterInstruction one
                    && one.getRegisterA() == register) {
                return i;
            }
        }
        return -1;
    }

    /** The kind of setting a class is, following its superclasses up to the Morphe base settings. */
    private static Kind kindOf(String type) {
        for (int depth = 0; type != null && depth < 10; depth++) {
            Kind kind = KINDS.get(type);
            if (kind != null) return kind;
            if (!type.startsWith(EXTENSION_PREFIX)) return null;
            ClassDef classDef = PatchFunctionsKt.classDefByOrNull(type);
            type = classDef == null ? null : classDef.getSuperclass();
        }
        return null;
    }

    /** Smali that stores the boxed value in p1, the default value parameter of the helper. Uses v0 and v1. */
    private static String valueSmali(Declaration declaration, String value) {
        switch (declaration.kind()) {
            case BOOLEAN: {
                String lower = value.toLowerCase(Locale.ROOT);
                if (!lower.equals("true") && !lower.equals("false")) {
                    throw new IllegalArgumentException("'" + value + "' is not true or false");
                }
                return "sget-object p1, Ljava/lang/Boolean;->" + lower.toUpperCase(Locale.ROOT) + ":Ljava/lang/Boolean;\n";
            }
            case INTEGER: {
                int number = parse(() -> Integer.parseInt(value), value, "a whole number");
                return "const v0, " + number + "\n"
                        + "invoke-static {v0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;\n"
                        + "move-result-object p1\n";
            }
            case LONG: {
                long number = parse(() -> Long.parseLong(value), value, "a whole number");
                return "const-wide v0, " + number + "L\n"
                        + "invoke-static {v0, v1}, Ljava/lang/Long;->valueOf(J)Ljava/lang/Long;\n"
                        + "move-result-object p1\n";
            }
            case FLOAT: {
                float number = parse(() -> Float.parseFloat(value), value, "a number");
                return "const v0, 0x" + Integer.toHexString(Float.floatToRawIntBits(number)) + "\n"
                        + "invoke-static {v0}, Ljava/lang/Float;->valueOf(F)Ljava/lang/Float;\n"
                        + "move-result-object p1\n";
            }
            case STRING:
                return "const-string p1, \"" + escape(value) + "\"\n";
            case ENUM: {
                String name = enumConstant(declaration.enumType(), value);
                return "move-object v0, p1\n"
                        + "check-cast v0, Ljava/lang/Enum;\n"
                        + "invoke-virtual {v0}, Ljava/lang/Enum;->getDeclaringClass()Ljava/lang/Class;\n"
                        + "move-result-object v0\n"
                        + "const-string v1, \"" + name + "\"\n"
                        + "invoke-static {v0, v1}, Ljava/lang/Enum;->valueOf(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/Enum;\n"
                        + "move-result-object p1\n";
            }
            default:
                throw new IllegalStateException();
        }
    }

    /** The enum constant named like value (any case), checked against the enum class in the app. */
    private static String enumConstant(String enumType, String value) {
        ClassDef enumClass = enumType == null ? null : PatchFunctionsKt.classDefByOrNull(enumType);
        if (enumClass == null) throw new IllegalArgumentException("cannot find the values of this setting");
        List<String> names = new ArrayList<>();
        for (Field field : enumClass.getFields()) {
            if (field.getType().equals(enumType) && (field.getAccessFlags() & 0x4000) != 0) { // ACC_ENUM
                if (field.getName().equalsIgnoreCase(value)) return field.getName();
                names.add(field.getName());
            }
        }
        throw new IllegalArgumentException("'" + value + "' is not one of " + names);
    }

    private interface Parser<T> { T parse(); }

    private static <T> T parse(Parser<T> parser, String value, String what) {
        try {
            return parser.parse();
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + value + "' is not " + what);
        }
    }

    private static String escape(String string) {
        StringBuilder escaped = new StringBuilder();
        for (char c : string.toCharArray()) {
            switch (c) {
                case '\\': escaped.append("\\\\"); break;
                case '"': escaped.append("\\\""); break;
                case '\n': escaped.append("\\n"); break;
                case '\t': escaped.append("\\t"); break;
                default:
                    if (c < 0x20 || c > 0x7e) escaped.append(String.format("\\u%04x", (int) c));
                    else escaped.append(c);
            }
        }
        return escaped.toString();
    }

    /** Throws a PatchException, which is a checked exception in Java. */
    private static RuntimeException fail(String message, Throwable cause) {
        throw DefaultSettingsPatch.<RuntimeException>sneakyThrow(new PatchException(message, cause));
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T sneakyThrow(Throwable throwable) throws T {
        throw (T) throwable;
    }

    private DefaultSettingsPatch() {}
}
