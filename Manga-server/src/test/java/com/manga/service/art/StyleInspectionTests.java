package com.manga.service.art;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.manga.common.enums.QcVerdict;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class StyleInspectionTests {
    @Test
    void styleReviewNeedsEvidenceOnAllFiveDimensions() {
        var inspection = new StyleInspection(null, null, null, null, null);
        ObjectNode result = new ObjectMapper().valueToTree(Map.of("verdict", "PASS", "confidence", 0.95,
                "linework", "细线", "coloring", "薄涂", "realism", "概括", "texture", "颗粒", "palette", "灰青"));
        assertThat(inspection.review("model", result).verdict()).isEqualTo(QcVerdict.PASS);

        for (String field : List.of("linework", "coloring", "realism", "texture", "palette")) {
            var missing = result.deepCopy();
            missing.remove(field);
            assertThat(inspection.review("model", missing).verdict()).isEqualTo(QcVerdict.NEEDS_HUMAN_REVIEW);
        }
        result.put("confidence", 0.5);
        assertThat(inspection.review("model", result).verdict()).isEqualTo(QcVerdict.NEEDS_HUMAN_REVIEW);
    }
}
