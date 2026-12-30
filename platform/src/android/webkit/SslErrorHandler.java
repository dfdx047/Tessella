// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package android.webkit;

/**
 * The container's android.webkit.SslErrorHandler.
 *
 * The archives answer their SSL errors with a proceed(); with no page to load
 * there is no error to answer, so both answers drop what they are given.
 */
public class SslErrorHandler {
    public void proceed() {
    }

    public void cancel() {
    }
}