package com.iafenvoy.mxt.sect.api;

import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.ContinentId;

public record ContinentInfo(ContinentId id, AtlasName name, long centerX, long centerZ, int domainCount,
                            int reach, double landScale) {
}
