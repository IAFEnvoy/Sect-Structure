package com.iafenvoy.mxt.sect.api;

import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.saturn.data.naming.LocalizedName;

public record ContinentInfo(ContinentId id, LocalizedName name, long centerX, long centerZ, int domainCount,
                            int reach, double landScale) {
}
