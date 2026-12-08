package app.creator.patches;

import app.morphe.patcher.patch.Option;
import app.morphe.patcher.patch.OptionKt;
import app.morphe.patcher.patch.Patch;
import app.morphe.patcher.patch.PatchDefinition;
import app.morphe.patcher.patch.PatchFunctionsKt;
import app.morphe.patcher.patch.PatchKt;
import app.morphe.patcher.util.Document;
import kotlin.Unit;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.util.logging.Logger;

/**
 * Changes the app name shown in the launcher, for apps whose patches bundle has no branding patch.
 * <p>
 * Sets {@code android:label} of the application and of every activity and activity alias that
 * the launcher shows (intent filter with action MAIN and category LAUNCHER) to the given name.
 * The launcher activity needs it too: Google Photos' HomeActivity has a label of its own,
 * which the launcher shows instead of the application label.
 */
@SuppressWarnings("unused")
public final class CustomAppNamePatch {
    private static final Logger LOG = Logger.getLogger(CustomAppNamePatch.class.getName());

    private static final String MAIN = "android.intent.action.MAIN";
    private static final String LAUNCHER = "android.intent.category.LAUNCHER";

    // Universal (any app), so it must be off by default: enable it with -e "Custom app name".
    public static final Patch customAppNamePatch = PatchKt.patch(
            "Custom app name",
            "Changes the app name shown in the launcher. For apps without a branding patch.",
            false,
            (PatchDefinition patch) -> {
                Option<String> appName = OptionKt.stringOption(patch, "appName", null, null,
                        "App name", "The app name shown in the launcher.",
                        true, (option, value) -> value != null && !value.isBlank());

                patch.execute(() -> {
                    String name = appName.getValue();
                    try (Document manifest = PatchFunctionsKt.document("AndroidManifest.xml")) {
                        ((Element) manifest.getElementsByTagName("application").item(0))
                                .setAttribute("android:label", name);
                        int launchers = 0;
                        for (String tag : new String[]{"activity", "activity-alias"}) {
                            NodeList elements = manifest.getElementsByTagName(tag);
                            for (int i = 0; i < elements.getLength(); i++) {
                                Element element = (Element) elements.item(i);
                                if (isLauncher(element)) {
                                    element.setAttribute("android:label", name);
                                    launchers++;
                                }
                            }
                        }
                        LOG.info("Custom app name: '" + name + "' (application and " + launchers + " launcher entries)");
                    }
                    return Unit.INSTANCE;
                });
                return Unit.INSTANCE;
            });

    /** Whether the component has an intent filter with action MAIN and category LAUNCHER. */
    private static boolean isLauncher(Element component) {
        NodeList filters = component.getElementsByTagName("intent-filter");
        for (int i = 0; i < filters.getLength(); i++) {
            Element filter = (Element) filters.item(i);
            if (hasName(filter, "action", MAIN) && hasName(filter, "category", LAUNCHER)) return true;
        }
        return false;
    }

    private static boolean hasName(Element filter, String tag, String name) {
        NodeList children = filter.getElementsByTagName(tag);
        for (int i = 0; i < children.getLength(); i++) {
            if (name.equals(((Element) children.item(i)).getAttribute("android:name"))) return true;
        }
        return false;
    }

    private CustomAppNamePatch() {}
}
