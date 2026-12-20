/*
 * Copyright (C) 2022 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/*
 * LINK-ONLY STUB of libvm_payload.so.
 *
 * Mirrors AOSP platform/packages/modules/Virtualization/vm_payload/stub/stub.c
 * (android-15.0.0_r1). It only exists so the payload can be linked outside the
 * AOSP build system ("libvm_payload#current" model). This library MUST NOT be
 * packaged into Microdroid-Payload.apk. The real libvm_payload.so is provided
 * by the Microdroid system image at runtime.
 */

__attribute__((visibility("default"))) void AVmPayload_notifyPayloadReady(void) {}
__attribute__((visibility("default"))) void AVmPayload_runVsockRpcServer(void) {}
__attribute__((visibility("default"))) void AVmPayload_getVmInstanceSecret(void) {}
__attribute__((visibility("default"))) void AVmPayload_getApkContentsPath(void) {}
__attribute__((visibility("default"))) void AVmPayload_getEncryptedStoragePath(void) {}
__attribute__((visibility("default"))) void AVmPayload_requestAttestation(void) {}
__attribute__((visibility("default"))) void AVmPayload_requestAttestationForTesting(void) {}
__attribute__((visibility("default"))) void AVmAttestationResult_getPrivateKey(void) {}
__attribute__((visibility("default"))) void AVmAttestationResult_sign(void) {}
__attribute__((visibility("default"))) void AVmAttestationResult_free(void) {}
__attribute__((visibility("default"))) void AVmAttestationStatus_toString(void) {}
__attribute__((visibility("default"))) void AVmAttestationResult_getCertificateCount(void) {}
__attribute__((visibility("default"))) void AVmAttestationResult_getCertificateAt(void) {}
