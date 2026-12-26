package com.griefprevention.historical;

import java.util.List;

/** Carries the vanilla connection list between callbacks on the same Netty event loop. */
public interface ConnectionRegistration
{
    void gp3d$registerOnActivation(List<Object> connections);
}
