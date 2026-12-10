package org.example.aispingboot.document;

import java.io.IOException;
import java.nio.file.Path;

/** Optional provider for models that accept images. OCR is handled independently. */
public interface ImageUnderstanding {
    String describe(Path image, String caption, String nearbyText) throws IOException;
}
