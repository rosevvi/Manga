package com.manga.service.art;

import com.manga.common.enums.QcVerdict;

public record StyleReview(String model, QcVerdict verdict, String linework, String coloring, String realism,
                          String texture, String palette, String suggestion) {}
