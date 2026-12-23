package com.iafenvoy.mxt.sect.api;

import com.iafenvoy.saturn.data.naming.LocalizedName;

public record DomainInfo(DomainId id, LocalizedName name, DomainTheme theme, long centerX, long centerZ,
                         double equivalentRadius) {
}
