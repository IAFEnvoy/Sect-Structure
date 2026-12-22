package com.iafenvoy.mxt.sect.api;

import com.iafenvoy.mxt.sect.atlas.AtlasName;

public record DomainInfo(DomainId id, AtlasName name, DomainTheme theme, long centerX, long centerZ,
                         double equivalentRadius) {
}
