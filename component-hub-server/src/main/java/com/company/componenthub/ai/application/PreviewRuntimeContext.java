package com.company.componenthub.ai.application;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Immutable per-attempt environment, explicitly passed through install, styles and bundling. */
public record PreviewRuntimeContext(String profileId, String nodeExecutable, String nodeVersion,
                                    String manager, String managerEntry, String managerVersion, String platform) {
    public List<String> command(List<String> original) {
        String name = Path.of(original.getFirst()).getFileName().toString().toLowerCase(Locale.ROOT);
        var command = new ArrayList<String>();
        if (name.equals(manager) || name.equals(manager + ".cmd") || name.equals(manager + ".exe")) {
            command.add(nodeExecutable);
            command.add(managerEntry);
        } else if (name.equals("node") || name.equals("node.exe")) {
            command.add(nodeExecutable);
        } else return original;
        command.addAll(original.subList(1, original.size()));
        return List.copyOf(command);
    }

    void configure(Map<String, String> environment) {
        String inherited = environment.entrySet().stream().filter(entry -> entry.getKey().equalsIgnoreCase("PATH"))
                .map(Map.Entry::getValue).findFirst().orElse("");
        environment.keySet().removeIf(key -> key.equalsIgnoreCase("PATH"));
        environment.put("PATH", Path.of(nodeExecutable).getParent() + File.pathSeparator + inherited);
    }

    String fingerprint() {
        return profileId + "\n" + nodeExecutable + "\n" + nodeVersion + "\n" + managerEntry + "\n" + managerVersion + "\n" + platform;
    }
}
