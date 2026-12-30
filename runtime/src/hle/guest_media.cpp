// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// The NDK media and camera APIs (libmediandk, libcamera2ndk).
//
// The guest's shim libraries export the platform's API-24 surface, and a call
// the registry does not know returns zero. For these two APIs zero is
// AMEDIA_OK / ACAMERA_OK, which tells the caller that an output it passed was
// written: a camera server that asks for the camera list after a null manager
// would read whatever its stack held. Nothing behind the container decodes or
// captures, so every call that answers with a status answers with the
// platform's generic error, as a device without the codec or the camera would.
// The other calls keep the zero answer: a null object, false, or no count.
//
// The names are the ones whose declared return type is media_status_t or
// camera_status_t in the NDK headers (API 24 stubs).
//
// libvulkan is answered the same way. Engines probe it before they pick a
// renderer -- Godot 4 opens it first and falls back to its GLES3 renderer when
// no instance can be made -- and without a shim the name resolved to the
// device's own 32-bit loader, which never answered: Godot stayed on a black
// window. The container renders through GLES only, so the loader exposes no
// device and every call that returns a VkResult reports
// VK_ERROR_INCOMPATIBLE_DRIVER.

#include <array>
#include <string>

#include "tessella/hle.h"

namespace tessella {
namespace {

constexpr std::uint32_t kMediaErrorUnknown = static_cast<std::uint32_t>(-10000);   // AMEDIA_ERROR_UNKNOWN
constexpr std::uint32_t kCameraErrorUnknown = static_cast<std::uint32_t>(-10000);  // ACAMERA_ERROR_UNKNOWN

constexpr std::array kMediaStatusCalls = {
    "AImageReader_acquireLatestImage",
    "AImageReader_acquireNextImage",
    "AImageReader_getFormat",
    "AImageReader_getHeight",
    "AImageReader_getMaxImages",
    "AImageReader_getWidth",
    "AImageReader_getWindow",
    "AImageReader_new",
    "AImageReader_setImageListener",
    "AImage_getCropRect",
    "AImage_getFormat",
    "AImage_getHeight",
    "AImage_getNumberOfPlanes",
    "AImage_getPlaneData",
    "AImage_getPlanePixelStride",
    "AImage_getPlaneRowStride",
    "AImage_getTimestamp",
    "AImage_getWidth",
    "AMediaCodecCryptoInfo_delete",
    "AMediaCodecCryptoInfo_getClearBytes",
    "AMediaCodecCryptoInfo_getEncryptedBytes",
    "AMediaCodecCryptoInfo_getIV",
    "AMediaCodecCryptoInfo_getKey",
    "AMediaCodec_configure",
    "AMediaCodec_delete",
    "AMediaCodec_flush",
    "AMediaCodec_queueInputBuffer",
    "AMediaCodec_queueSecureInputBuffer",
    "AMediaCodec_releaseOutputBuffer",
    "AMediaCodec_releaseOutputBufferAtTime",
    "AMediaCodec_setOutputSurface",
    "AMediaCodec_start",
    "AMediaCodec_stop",
    "AMediaDrm_closeSession",
    "AMediaDrm_decrypt",
    "AMediaDrm_encrypt",
    "AMediaDrm_getKeyRequest",
    "AMediaDrm_getPropertyByteArray",
    "AMediaDrm_getPropertyString",
    "AMediaDrm_getProvisionRequest",
    "AMediaDrm_getSecureStops",
    "AMediaDrm_openSession",
    "AMediaDrm_provideKeyResponse",
    "AMediaDrm_provideProvisionResponse",
    "AMediaDrm_queryKeyStatus",
    "AMediaDrm_releaseSecureStops",
    "AMediaDrm_removeKeys",
    "AMediaDrm_restoreKeys",
    "AMediaDrm_setOnEventListener",
    "AMediaDrm_setPropertyByteArray",
    "AMediaDrm_setPropertyString",
    "AMediaDrm_sign",
    "AMediaDrm_verify",
    "AMediaExtractor_delete",
    "AMediaExtractor_seekTo",
    "AMediaExtractor_selectTrack",
    "AMediaExtractor_setDataSource",
    "AMediaExtractor_setDataSourceFd",
    "AMediaExtractor_unselectTrack",
    "AMediaFormat_delete",
    "AMediaMuxer_delete",
    "AMediaMuxer_setLocation",
    "AMediaMuxer_setOrientationHint",
    "AMediaMuxer_start",
    "AMediaMuxer_stop",
    "AMediaMuxer_writeSampleData",
};

constexpr std::array kCameraStatusCalls = {
    "ACameraCaptureSession_abortCaptures",
    "ACameraCaptureSession_capture",
    "ACameraCaptureSession_getDevice",
    "ACameraCaptureSession_setRepeatingRequest",
    "ACameraCaptureSession_stopRepeating",
    "ACameraDevice_close",
    "ACameraDevice_createCaptureRequest",
    "ACameraDevice_createCaptureSession",
    "ACameraManager_getCameraCharacteristics",
    "ACameraManager_getCameraIdList",
    "ACameraManager_openCamera",
    "ACameraManager_registerAvailabilityCallback",
    "ACameraManager_unregisterAvailabilityCallback",
    "ACameraMetadata_getAllTags",
    "ACameraMetadata_getConstEntry",
    "ACameraOutputTarget_create",
    "ACaptureRequest_addTarget",
    "ACaptureRequest_getAllTags",
    "ACaptureRequest_getConstEntry",
    "ACaptureRequest_removeTarget",
    "ACaptureRequest_setEntry_double",
    "ACaptureRequest_setEntry_float",
    "ACaptureRequest_setEntry_i32",
    "ACaptureRequest_setEntry_i64",
    "ACaptureRequest_setEntry_rational",
    "ACaptureRequest_setEntry_u8",
    "ACaptureSessionOutputContainer_add",
    "ACaptureSessionOutputContainer_create",
    "ACaptureSessionOutputContainer_remove",
    "ACaptureSessionOutput_create",
};

constexpr std::uint32_t kVulkanIncompatibleDriver = static_cast<std::uint32_t>(-9);

constexpr std::array kVulkanCalls = {
    "vkAcquireNextImageKHR",
    "vkAllocateCommandBuffers",
    "vkAllocateDescriptorSets",
    "vkAllocateMemory",
    "vkBeginCommandBuffer",
    "vkBindBufferMemory",
    "vkBindImageMemory",
    "vkCmdBeginQuery",
    "vkCmdBeginRenderPass",
    "vkCmdBindDescriptorSets",
    "vkCmdBindIndexBuffer",
    "vkCmdBindPipeline",
    "vkCmdBindVertexBuffers",
    "vkCmdBlitImage",
    "vkCmdClearAttachments",
    "vkCmdClearColorImage",
    "vkCmdClearDepthStencilImage",
    "vkCmdCopyBuffer",
    "vkCmdCopyBufferToImage",
    "vkCmdCopyImage",
    "vkCmdCopyImageToBuffer",
    "vkCmdCopyQueryPoolResults",
    "vkCmdDispatch",
    "vkCmdDispatchIndirect",
    "vkCmdDraw",
    "vkCmdDrawIndexed",
    "vkCmdDrawIndexedIndirect",
    "vkCmdDrawIndirect",
    "vkCmdEndQuery",
    "vkCmdEndRenderPass",
    "vkCmdExecuteCommands",
    "vkCmdFillBuffer",
    "vkCmdNextSubpass",
    "vkCmdPipelineBarrier",
    "vkCmdPushConstants",
    "vkCmdResetEvent",
    "vkCmdResetQueryPool",
    "vkCmdResolveImage",
    "vkCmdSetBlendConstants",
    "vkCmdSetDepthBias",
    "vkCmdSetDepthBounds",
    "vkCmdSetEvent",
    "vkCmdSetLineWidth",
    "vkCmdSetScissor",
    "vkCmdSetStencilCompareMask",
    "vkCmdSetStencilReference",
    "vkCmdSetStencilWriteMask",
    "vkCmdSetViewport",
    "vkCmdUpdateBuffer",
    "vkCmdWaitEvents",
    "vkCmdWriteTimestamp",
    "vkCreateAndroidSurfaceKHR",
    "vkCreateBuffer",
    "vkCreateBufferView",
    "vkCreateCommandPool",
    "vkCreateComputePipelines",
    "vkCreateDescriptorPool",
    "vkCreateDescriptorSetLayout",
    "vkCreateDevice",
    "vkCreateEvent",
    "vkCreateFence",
    "vkCreateFramebuffer",
    "vkCreateGraphicsPipelines",
    "vkCreateImage",
    "vkCreateImageView",
    "vkCreateInstance",
    "vkCreatePipelineCache",
    "vkCreatePipelineLayout",
    "vkCreateQueryPool",
    "vkCreateRenderPass",
    "vkCreateSampler",
    "vkCreateSemaphore",
    "vkCreateShaderModule",
    "vkCreateSwapchainKHR",
    "vkDestroyBuffer",
    "vkDestroyBufferView",
    "vkDestroyCommandPool",
    "vkDestroyDescriptorPool",
    "vkDestroyDescriptorSetLayout",
    "vkDestroyDevice",
    "vkDestroyEvent",
    "vkDestroyFence",
    "vkDestroyFramebuffer",
    "vkDestroyImage",
    "vkDestroyImageView",
    "vkDestroyInstance",
    "vkDestroyPipeline",
    "vkDestroyPipelineCache",
    "vkDestroyPipelineLayout",
    "vkDestroyQueryPool",
    "vkDestroyRenderPass",
    "vkDestroySampler",
    "vkDestroySemaphore",
    "vkDestroyShaderModule",
    "vkDestroySurfaceKHR",
    "vkDestroySwapchainKHR",
    "vkDeviceWaitIdle",
    "vkEndCommandBuffer",
    "vkEnumerateDeviceExtensionProperties",
    "vkEnumerateDeviceLayerProperties",
    "vkEnumerateInstanceExtensionProperties",
    "vkEnumerateInstanceLayerProperties",
    "vkEnumeratePhysicalDevices",
    "vkFlushMappedMemoryRanges",
    "vkFreeCommandBuffers",
    "vkFreeDescriptorSets",
    "vkFreeMemory",
    "vkGetBufferMemoryRequirements",
    "vkGetDeviceMemoryCommitment",
    "vkGetDeviceQueue",
    "vkGetEventStatus",
    "vkGetFenceStatus",
    "vkGetImageMemoryRequirements",
    "vkGetImageSparseMemoryRequirements",
    "vkGetImageSubresourceLayout",
    "vkGetPhysicalDeviceFeatures",
    "vkGetPhysicalDeviceFormatProperties",
    "vkGetPhysicalDeviceImageFormatProperties",
    "vkGetPhysicalDeviceMemoryProperties",
    "vkGetPhysicalDeviceProperties",
    "vkGetPhysicalDeviceQueueFamilyProperties",
    "vkGetPhysicalDeviceSparseImageFormatProperties",
    "vkGetPhysicalDeviceSurfaceCapabilitiesKHR",
    "vkGetPhysicalDeviceSurfaceFormatsKHR",
    "vkGetPhysicalDeviceSurfacePresentModesKHR",
    "vkGetPhysicalDeviceSurfaceSupportKHR",
    "vkGetPipelineCacheData",
    "vkGetQueryPoolResults",
    "vkGetRenderAreaGranularity",
    "vkGetSwapchainImagesKHR",
    "vkInvalidateMappedMemoryRanges",
    "vkMapMemory",
    "vkMergePipelineCaches",
    "vkQueueBindSparse",
    "vkQueuePresentKHR",
    "vkQueueSubmit",
    "vkQueueWaitIdle",
    "vkResetCommandBuffer",
    "vkResetCommandPool",
    "vkResetDescriptorPool",
    "vkResetEvent",
    "vkResetFences",
    "vkSetEvent",
    "vkUnmapMemory",
    "vkUpdateDescriptorSets",
    "vkWaitForFences",
};

}  // namespace

void RegisterMediaFunctions(HleRegistry& registry) {
    for (const char* name : kMediaStatusCalls) {
        registry.Add(name, [](HleCall& call) { call.Return(kMediaErrorUnknown); });
    }
    for (const char* name : kCameraStatusCalls) {
        registry.Add(name, [](HleCall& call) { call.Return(kCameraErrorUnknown); });
    }
    for (const char* name : kVulkanCalls) {
        registry.Add(name, [](HleCall& call) { call.Return(kVulkanIncompatibleDriver); });
    }
    // A loader such as volk takes every entry point from vkGetInstanceProcAddr
    // and calls what it got without asking again, so a known name answers
    // with the same failing entry its export has. Anything else is null, as
    // on a loader that does not know the name.
    for (const char* name : {"vkGetInstanceProcAddr", "vkGetDeviceProcAddr"}) {
        registry.Add(name, [&registry](HleCall& call) {
            std::string wanted;
            if (!call.ReadCString(call.Arg(1), wanted, 128)) {
                call.Return(0);
                return;
            }
            for (const char* known : kVulkanCalls) {
                if (wanted == known) {
                    call.Return(registry.Resolve(wanted));
                    return;
                }
            }
            call.Return(0);
        });
    }
}

}  // namespace tessella
