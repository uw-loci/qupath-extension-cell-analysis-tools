package qupath.ext.qpcat;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;
import qupath.lib.gui.extensions.QuPathExtension;

/** QuPath finds the extension through META-INF/services; the entry must name the class that exists. */
class ExtensionServiceEntryTest {

    @Test
    void theServicesFileNamesTheEntryClass() {
        List<String> providers = ServiceLoader.load(QuPathExtension.class).stream()
                .map(p -> p.type().getName())
                .toList();
        assertTrue(providers.contains(QpcatExtension.class.getName()), "providers found: " + providers);
    }
}
