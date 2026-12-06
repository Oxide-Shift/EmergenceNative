// Generated from pinned Vulkan-Headers v1.4.313; see LICENSES/Vulkan-Headers.txt.
static void dump(std::ostream& o, const VkPhysicalDeviceLimits& v) {
 o << "[VkPhysicalDeviceLimits]\n";
 o << "maxImageDimension1D="; o << v.maxImageDimension1D; o << "\n";
 o << "maxImageDimension2D="; o << v.maxImageDimension2D; o << "\n";
 o << "maxImageDimension3D="; o << v.maxImageDimension3D; o << "\n";
 o << "maxImageDimensionCube="; o << v.maxImageDimensionCube; o << "\n";
 o << "maxImageArrayLayers="; o << v.maxImageArrayLayers; o << "\n";
 o << "maxTexelBufferElements="; o << v.maxTexelBufferElements; o << "\n";
 o << "maxUniformBufferRange="; o << v.maxUniformBufferRange; o << "\n";
 o << "maxStorageBufferRange="; o << v.maxStorageBufferRange; o << "\n";
 o << "maxPushConstantsSize="; o << v.maxPushConstantsSize; o << "\n";
 o << "maxMemoryAllocationCount="; o << v.maxMemoryAllocationCount; o << "\n";
 o << "maxSamplerAllocationCount="; o << v.maxSamplerAllocationCount; o << "\n";
 o << "bufferImageGranularity="; o << v.bufferImageGranularity; o << "\n";
 o << "sparseAddressSpaceSize="; o << v.sparseAddressSpaceSize; o << "\n";
 o << "maxBoundDescriptorSets="; o << v.maxBoundDescriptorSets; o << "\n";
 o << "maxPerStageDescriptorSamplers="; o << v.maxPerStageDescriptorSamplers; o << "\n";
 o << "maxPerStageDescriptorUniformBuffers="; o << v.maxPerStageDescriptorUniformBuffers; o << "\n";
 o << "maxPerStageDescriptorStorageBuffers="; o << v.maxPerStageDescriptorStorageBuffers; o << "\n";
 o << "maxPerStageDescriptorSampledImages="; o << v.maxPerStageDescriptorSampledImages; o << "\n";
 o << "maxPerStageDescriptorStorageImages="; o << v.maxPerStageDescriptorStorageImages; o << "\n";
 o << "maxPerStageDescriptorInputAttachments="; o << v.maxPerStageDescriptorInputAttachments; o << "\n";
 o << "maxPerStageResources="; o << v.maxPerStageResources; o << "\n";
 o << "maxDescriptorSetSamplers="; o << v.maxDescriptorSetSamplers; o << "\n";
 o << "maxDescriptorSetUniformBuffers="; o << v.maxDescriptorSetUniformBuffers; o << "\n";
 o << "maxDescriptorSetUniformBuffersDynamic="; o << v.maxDescriptorSetUniformBuffersDynamic; o << "\n";
 o << "maxDescriptorSetStorageBuffers="; o << v.maxDescriptorSetStorageBuffers; o << "\n";
 o << "maxDescriptorSetStorageBuffersDynamic="; o << v.maxDescriptorSetStorageBuffersDynamic; o << "\n";
 o << "maxDescriptorSetSampledImages="; o << v.maxDescriptorSetSampledImages; o << "\n";
 o << "maxDescriptorSetStorageImages="; o << v.maxDescriptorSetStorageImages; o << "\n";
 o << "maxDescriptorSetInputAttachments="; o << v.maxDescriptorSetInputAttachments; o << "\n";
 o << "maxVertexInputAttributes="; o << v.maxVertexInputAttributes; o << "\n";
 o << "maxVertexInputBindings="; o << v.maxVertexInputBindings; o << "\n";
 o << "maxVertexInputAttributeOffset="; o << v.maxVertexInputAttributeOffset; o << "\n";
 o << "maxVertexInputBindingStride="; o << v.maxVertexInputBindingStride; o << "\n";
 o << "maxVertexOutputComponents="; o << v.maxVertexOutputComponents; o << "\n";
 o << "maxTessellationGenerationLevel="; o << v.maxTessellationGenerationLevel; o << "\n";
 o << "maxTessellationPatchSize="; o << v.maxTessellationPatchSize; o << "\n";
 o << "maxTessellationControlPerVertexInputComponents="; o << v.maxTessellationControlPerVertexInputComponents; o << "\n";
 o << "maxTessellationControlPerVertexOutputComponents="; o << v.maxTessellationControlPerVertexOutputComponents; o << "\n";
 o << "maxTessellationControlPerPatchOutputComponents="; o << v.maxTessellationControlPerPatchOutputComponents; o << "\n";
 o << "maxTessellationControlTotalOutputComponents="; o << v.maxTessellationControlTotalOutputComponents; o << "\n";
 o << "maxTessellationEvaluationInputComponents="; o << v.maxTessellationEvaluationInputComponents; o << "\n";
 o << "maxTessellationEvaluationOutputComponents="; o << v.maxTessellationEvaluationOutputComponents; o << "\n";
 o << "maxGeometryShaderInvocations="; o << v.maxGeometryShaderInvocations; o << "\n";
 o << "maxGeometryInputComponents="; o << v.maxGeometryInputComponents; o << "\n";
 o << "maxGeometryOutputComponents="; o << v.maxGeometryOutputComponents; o << "\n";
 o << "maxGeometryOutputVertices="; o << v.maxGeometryOutputVertices; o << "\n";
 o << "maxGeometryTotalOutputComponents="; o << v.maxGeometryTotalOutputComponents; o << "\n";
 o << "maxFragmentInputComponents="; o << v.maxFragmentInputComponents; o << "\n";
 o << "maxFragmentOutputAttachments="; o << v.maxFragmentOutputAttachments; o << "\n";
 o << "maxFragmentDualSrcAttachments="; o << v.maxFragmentDualSrcAttachments; o << "\n";
 o << "maxFragmentCombinedOutputResources="; o << v.maxFragmentCombinedOutputResources; o << "\n";
 o << "maxComputeSharedMemorySize="; o << v.maxComputeSharedMemorySize; o << "\n";
 o << "maxComputeWorkGroupCount="; for(auto x:v.maxComputeWorkGroupCount) o << +x << ","; o << "\n";
 o << "maxComputeWorkGroupInvocations="; o << v.maxComputeWorkGroupInvocations; o << "\n";
 o << "maxComputeWorkGroupSize="; for(auto x:v.maxComputeWorkGroupSize) o << +x << ","; o << "\n";
 o << "subPixelPrecisionBits="; o << v.subPixelPrecisionBits; o << "\n";
 o << "subTexelPrecisionBits="; o << v.subTexelPrecisionBits; o << "\n";
 o << "mipmapPrecisionBits="; o << v.mipmapPrecisionBits; o << "\n";
 o << "maxDrawIndexedIndexValue="; o << v.maxDrawIndexedIndexValue; o << "\n";
 o << "maxDrawIndirectCount="; o << v.maxDrawIndirectCount; o << "\n";
 o << "maxSamplerLodBias="; o << v.maxSamplerLodBias; o << "\n";
 o << "maxSamplerAnisotropy="; o << v.maxSamplerAnisotropy; o << "\n";
 o << "maxViewports="; o << v.maxViewports; o << "\n";
 o << "maxViewportDimensions="; for(auto x:v.maxViewportDimensions) o << +x << ","; o << "\n";
 o << "viewportBoundsRange="; for(auto x:v.viewportBoundsRange) o << +x << ","; o << "\n";
 o << "viewportSubPixelBits="; o << v.viewportSubPixelBits; o << "\n";
 o << "minMemoryMapAlignment="; o << v.minMemoryMapAlignment; o << "\n";
 o << "minTexelBufferOffsetAlignment="; o << v.minTexelBufferOffsetAlignment; o << "\n";
 o << "minUniformBufferOffsetAlignment="; o << v.minUniformBufferOffsetAlignment; o << "\n";
 o << "minStorageBufferOffsetAlignment="; o << v.minStorageBufferOffsetAlignment; o << "\n";
 o << "minTexelOffset="; o << v.minTexelOffset; o << "\n";
 o << "maxTexelOffset="; o << v.maxTexelOffset; o << "\n";
 o << "minTexelGatherOffset="; o << v.minTexelGatherOffset; o << "\n";
 o << "maxTexelGatherOffset="; o << v.maxTexelGatherOffset; o << "\n";
 o << "minInterpolationOffset="; o << v.minInterpolationOffset; o << "\n";
 o << "maxInterpolationOffset="; o << v.maxInterpolationOffset; o << "\n";
 o << "subPixelInterpolationOffsetBits="; o << v.subPixelInterpolationOffsetBits; o << "\n";
 o << "maxFramebufferWidth="; o << v.maxFramebufferWidth; o << "\n";
 o << "maxFramebufferHeight="; o << v.maxFramebufferHeight; o << "\n";
 o << "maxFramebufferLayers="; o << v.maxFramebufferLayers; o << "\n";
 o << "framebufferColorSampleCounts="; o << v.framebufferColorSampleCounts; o << "\n";
 o << "framebufferDepthSampleCounts="; o << v.framebufferDepthSampleCounts; o << "\n";
 o << "framebufferStencilSampleCounts="; o << v.framebufferStencilSampleCounts; o << "\n";
 o << "framebufferNoAttachmentsSampleCounts="; o << v.framebufferNoAttachmentsSampleCounts; o << "\n";
 o << "maxColorAttachments="; o << v.maxColorAttachments; o << "\n";
 o << "sampledImageColorSampleCounts="; o << v.sampledImageColorSampleCounts; o << "\n";
 o << "sampledImageIntegerSampleCounts="; o << v.sampledImageIntegerSampleCounts; o << "\n";
 o << "sampledImageDepthSampleCounts="; o << v.sampledImageDepthSampleCounts; o << "\n";
 o << "sampledImageStencilSampleCounts="; o << v.sampledImageStencilSampleCounts; o << "\n";
 o << "storageImageSampleCounts="; o << v.storageImageSampleCounts; o << "\n";
 o << "maxSampleMaskWords="; o << v.maxSampleMaskWords; o << "\n";
 o << "timestampComputeAndGraphics="; o << v.timestampComputeAndGraphics; o << "\n";
 o << "timestampPeriod="; o << v.timestampPeriod; o << "\n";
 o << "maxClipDistances="; o << v.maxClipDistances; o << "\n";
 o << "maxCullDistances="; o << v.maxCullDistances; o << "\n";
 o << "maxCombinedClipAndCullDistances="; o << v.maxCombinedClipAndCullDistances; o << "\n";
 o << "discreteQueuePriorities="; o << v.discreteQueuePriorities; o << "\n";
 o << "pointSizeRange="; for(auto x:v.pointSizeRange) o << +x << ","; o << "\n";
 o << "lineWidthRange="; for(auto x:v.lineWidthRange) o << +x << ","; o << "\n";
 o << "pointSizeGranularity="; o << v.pointSizeGranularity; o << "\n";
 o << "lineWidthGranularity="; o << v.lineWidthGranularity; o << "\n";
 o << "strictLines="; o << v.strictLines; o << "\n";
 o << "standardSampleLocations="; o << v.standardSampleLocations; o << "\n";
 o << "optimalBufferCopyOffsetAlignment="; o << v.optimalBufferCopyOffsetAlignment; o << "\n";
 o << "optimalBufferCopyRowPitchAlignment="; o << v.optimalBufferCopyRowPitchAlignment; o << "\n";
 o << "nonCoherentAtomSize="; o << v.nonCoherentAtomSize; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDeviceSparseProperties& v) {
 o << "[VkPhysicalDeviceSparseProperties]\n";
 o << "residencyStandard2DBlockShape="; o << v.residencyStandard2DBlockShape; o << "\n";
 o << "residencyStandard2DMultisampleBlockShape="; o << v.residencyStandard2DMultisampleBlockShape; o << "\n";
 o << "residencyStandard3DBlockShape="; o << v.residencyStandard3DBlockShape; o << "\n";
 o << "residencyAlignedMipSize="; o << v.residencyAlignedMipSize; o << "\n";
 o << "residencyNonResidentStrict="; o << v.residencyNonResidentStrict; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDeviceFeatures& v) {
 o << "[VkPhysicalDeviceFeatures]\n";
 o << "robustBufferAccess="; o << v.robustBufferAccess; o << "\n";
 o << "fullDrawIndexUint32="; o << v.fullDrawIndexUint32; o << "\n";
 o << "imageCubeArray="; o << v.imageCubeArray; o << "\n";
 o << "independentBlend="; o << v.independentBlend; o << "\n";
 o << "geometryShader="; o << v.geometryShader; o << "\n";
 o << "tessellationShader="; o << v.tessellationShader; o << "\n";
 o << "sampleRateShading="; o << v.sampleRateShading; o << "\n";
 o << "dualSrcBlend="; o << v.dualSrcBlend; o << "\n";
 o << "logicOp="; o << v.logicOp; o << "\n";
 o << "multiDrawIndirect="; o << v.multiDrawIndirect; o << "\n";
 o << "drawIndirectFirstInstance="; o << v.drawIndirectFirstInstance; o << "\n";
 o << "depthClamp="; o << v.depthClamp; o << "\n";
 o << "depthBiasClamp="; o << v.depthBiasClamp; o << "\n";
 o << "fillModeNonSolid="; o << v.fillModeNonSolid; o << "\n";
 o << "depthBounds="; o << v.depthBounds; o << "\n";
 o << "wideLines="; o << v.wideLines; o << "\n";
 o << "largePoints="; o << v.largePoints; o << "\n";
 o << "alphaToOne="; o << v.alphaToOne; o << "\n";
 o << "multiViewport="; o << v.multiViewport; o << "\n";
 o << "samplerAnisotropy="; o << v.samplerAnisotropy; o << "\n";
 o << "textureCompressionETC2="; o << v.textureCompressionETC2; o << "\n";
 o << "textureCompressionASTC_LDR="; o << v.textureCompressionASTC_LDR; o << "\n";
 o << "textureCompressionBC="; o << v.textureCompressionBC; o << "\n";
 o << "occlusionQueryPrecise="; o << v.occlusionQueryPrecise; o << "\n";
 o << "pipelineStatisticsQuery="; o << v.pipelineStatisticsQuery; o << "\n";
 o << "vertexPipelineStoresAndAtomics="; o << v.vertexPipelineStoresAndAtomics; o << "\n";
 o << "fragmentStoresAndAtomics="; o << v.fragmentStoresAndAtomics; o << "\n";
 o << "shaderTessellationAndGeometryPointSize="; o << v.shaderTessellationAndGeometryPointSize; o << "\n";
 o << "shaderImageGatherExtended="; o << v.shaderImageGatherExtended; o << "\n";
 o << "shaderStorageImageExtendedFormats="; o << v.shaderStorageImageExtendedFormats; o << "\n";
 o << "shaderStorageImageMultisample="; o << v.shaderStorageImageMultisample; o << "\n";
 o << "shaderStorageImageReadWithoutFormat="; o << v.shaderStorageImageReadWithoutFormat; o << "\n";
 o << "shaderStorageImageWriteWithoutFormat="; o << v.shaderStorageImageWriteWithoutFormat; o << "\n";
 o << "shaderUniformBufferArrayDynamicIndexing="; o << v.shaderUniformBufferArrayDynamicIndexing; o << "\n";
 o << "shaderSampledImageArrayDynamicIndexing="; o << v.shaderSampledImageArrayDynamicIndexing; o << "\n";
 o << "shaderStorageBufferArrayDynamicIndexing="; o << v.shaderStorageBufferArrayDynamicIndexing; o << "\n";
 o << "shaderStorageImageArrayDynamicIndexing="; o << v.shaderStorageImageArrayDynamicIndexing; o << "\n";
 o << "shaderClipDistance="; o << v.shaderClipDistance; o << "\n";
 o << "shaderCullDistance="; o << v.shaderCullDistance; o << "\n";
 o << "shaderFloat64="; o << v.shaderFloat64; o << "\n";
 o << "shaderInt64="; o << v.shaderInt64; o << "\n";
 o << "shaderInt16="; o << v.shaderInt16; o << "\n";
 o << "shaderResourceResidency="; o << v.shaderResourceResidency; o << "\n";
 o << "shaderResourceMinLod="; o << v.shaderResourceMinLod; o << "\n";
 o << "sparseBinding="; o << v.sparseBinding; o << "\n";
 o << "sparseResidencyBuffer="; o << v.sparseResidencyBuffer; o << "\n";
 o << "sparseResidencyImage2D="; o << v.sparseResidencyImage2D; o << "\n";
 o << "sparseResidencyImage3D="; o << v.sparseResidencyImage3D; o << "\n";
 o << "sparseResidency2Samples="; o << v.sparseResidency2Samples; o << "\n";
 o << "sparseResidency4Samples="; o << v.sparseResidency4Samples; o << "\n";
 o << "sparseResidency8Samples="; o << v.sparseResidency8Samples; o << "\n";
 o << "sparseResidency16Samples="; o << v.sparseResidency16Samples; o << "\n";
 o << "sparseResidencyAliased="; o << v.sparseResidencyAliased; o << "\n";
 o << "variableMultisampleRate="; o << v.variableMultisampleRate; o << "\n";
 o << "inheritedQueries="; o << v.inheritedQueries; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDeviceVulkan11Features& v) {
 o << "[VkPhysicalDeviceVulkan11Features]\n";
 o << "storageBuffer16BitAccess="; o << v.storageBuffer16BitAccess; o << "\n";
 o << "uniformAndStorageBuffer16BitAccess="; o << v.uniformAndStorageBuffer16BitAccess; o << "\n";
 o << "storagePushConstant16="; o << v.storagePushConstant16; o << "\n";
 o << "storageInputOutput16="; o << v.storageInputOutput16; o << "\n";
 o << "multiview="; o << v.multiview; o << "\n";
 o << "multiviewGeometryShader="; o << v.multiviewGeometryShader; o << "\n";
 o << "multiviewTessellationShader="; o << v.multiviewTessellationShader; o << "\n";
 o << "variablePointersStorageBuffer="; o << v.variablePointersStorageBuffer; o << "\n";
 o << "variablePointers="; o << v.variablePointers; o << "\n";
 o << "protectedMemory="; o << v.protectedMemory; o << "\n";
 o << "samplerYcbcrConversion="; o << v.samplerYcbcrConversion; o << "\n";
 o << "shaderDrawParameters="; o << v.shaderDrawParameters; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDeviceVulkan12Features& v) {
 o << "[VkPhysicalDeviceVulkan12Features]\n";
 o << "samplerMirrorClampToEdge="; o << v.samplerMirrorClampToEdge; o << "\n";
 o << "drawIndirectCount="; o << v.drawIndirectCount; o << "\n";
 o << "storageBuffer8BitAccess="; o << v.storageBuffer8BitAccess; o << "\n";
 o << "uniformAndStorageBuffer8BitAccess="; o << v.uniformAndStorageBuffer8BitAccess; o << "\n";
 o << "storagePushConstant8="; o << v.storagePushConstant8; o << "\n";
 o << "shaderBufferInt64Atomics="; o << v.shaderBufferInt64Atomics; o << "\n";
 o << "shaderSharedInt64Atomics="; o << v.shaderSharedInt64Atomics; o << "\n";
 o << "shaderFloat16="; o << v.shaderFloat16; o << "\n";
 o << "shaderInt8="; o << v.shaderInt8; o << "\n";
 o << "descriptorIndexing="; o << v.descriptorIndexing; o << "\n";
 o << "shaderInputAttachmentArrayDynamicIndexing="; o << v.shaderInputAttachmentArrayDynamicIndexing; o << "\n";
 o << "shaderUniformTexelBufferArrayDynamicIndexing="; o << v.shaderUniformTexelBufferArrayDynamicIndexing; o << "\n";
 o << "shaderStorageTexelBufferArrayDynamicIndexing="; o << v.shaderStorageTexelBufferArrayDynamicIndexing; o << "\n";
 o << "shaderUniformBufferArrayNonUniformIndexing="; o << v.shaderUniformBufferArrayNonUniformIndexing; o << "\n";
 o << "shaderSampledImageArrayNonUniformIndexing="; o << v.shaderSampledImageArrayNonUniformIndexing; o << "\n";
 o << "shaderStorageBufferArrayNonUniformIndexing="; o << v.shaderStorageBufferArrayNonUniformIndexing; o << "\n";
 o << "shaderStorageImageArrayNonUniformIndexing="; o << v.shaderStorageImageArrayNonUniformIndexing; o << "\n";
 o << "shaderInputAttachmentArrayNonUniformIndexing="; o << v.shaderInputAttachmentArrayNonUniformIndexing; o << "\n";
 o << "shaderUniformTexelBufferArrayNonUniformIndexing="; o << v.shaderUniformTexelBufferArrayNonUniformIndexing; o << "\n";
 o << "shaderStorageTexelBufferArrayNonUniformIndexing="; o << v.shaderStorageTexelBufferArrayNonUniformIndexing; o << "\n";
 o << "descriptorBindingUniformBufferUpdateAfterBind="; o << v.descriptorBindingUniformBufferUpdateAfterBind; o << "\n";
 o << "descriptorBindingSampledImageUpdateAfterBind="; o << v.descriptorBindingSampledImageUpdateAfterBind; o << "\n";
 o << "descriptorBindingStorageImageUpdateAfterBind="; o << v.descriptorBindingStorageImageUpdateAfterBind; o << "\n";
 o << "descriptorBindingStorageBufferUpdateAfterBind="; o << v.descriptorBindingStorageBufferUpdateAfterBind; o << "\n";
 o << "descriptorBindingUniformTexelBufferUpdateAfterBind="; o << v.descriptorBindingUniformTexelBufferUpdateAfterBind; o << "\n";
 o << "descriptorBindingStorageTexelBufferUpdateAfterBind="; o << v.descriptorBindingStorageTexelBufferUpdateAfterBind; o << "\n";
 o << "descriptorBindingUpdateUnusedWhilePending="; o << v.descriptorBindingUpdateUnusedWhilePending; o << "\n";
 o << "descriptorBindingPartiallyBound="; o << v.descriptorBindingPartiallyBound; o << "\n";
 o << "descriptorBindingVariableDescriptorCount="; o << v.descriptorBindingVariableDescriptorCount; o << "\n";
 o << "runtimeDescriptorArray="; o << v.runtimeDescriptorArray; o << "\n";
 o << "samplerFilterMinmax="; o << v.samplerFilterMinmax; o << "\n";
 o << "scalarBlockLayout="; o << v.scalarBlockLayout; o << "\n";
 o << "imagelessFramebuffer="; o << v.imagelessFramebuffer; o << "\n";
 o << "uniformBufferStandardLayout="; o << v.uniformBufferStandardLayout; o << "\n";
 o << "shaderSubgroupExtendedTypes="; o << v.shaderSubgroupExtendedTypes; o << "\n";
 o << "separateDepthStencilLayouts="; o << v.separateDepthStencilLayouts; o << "\n";
 o << "hostQueryReset="; o << v.hostQueryReset; o << "\n";
 o << "timelineSemaphore="; o << v.timelineSemaphore; o << "\n";
 o << "bufferDeviceAddress="; o << v.bufferDeviceAddress; o << "\n";
 o << "bufferDeviceAddressCaptureReplay="; o << v.bufferDeviceAddressCaptureReplay; o << "\n";
 o << "bufferDeviceAddressMultiDevice="; o << v.bufferDeviceAddressMultiDevice; o << "\n";
 o << "vulkanMemoryModel="; o << v.vulkanMemoryModel; o << "\n";
 o << "vulkanMemoryModelDeviceScope="; o << v.vulkanMemoryModelDeviceScope; o << "\n";
 o << "vulkanMemoryModelAvailabilityVisibilityChains="; o << v.vulkanMemoryModelAvailabilityVisibilityChains; o << "\n";
 o << "shaderOutputViewportIndex="; o << v.shaderOutputViewportIndex; o << "\n";
 o << "shaderOutputLayer="; o << v.shaderOutputLayer; o << "\n";
 o << "subgroupBroadcastDynamicId="; o << v.subgroupBroadcastDynamicId; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDeviceVulkan13Features& v) {
 o << "[VkPhysicalDeviceVulkan13Features]\n";
 o << "robustImageAccess="; o << v.robustImageAccess; o << "\n";
 o << "inlineUniformBlock="; o << v.inlineUniformBlock; o << "\n";
 o << "descriptorBindingInlineUniformBlockUpdateAfterBind="; o << v.descriptorBindingInlineUniformBlockUpdateAfterBind; o << "\n";
 o << "pipelineCreationCacheControl="; o << v.pipelineCreationCacheControl; o << "\n";
 o << "privateData="; o << v.privateData; o << "\n";
 o << "shaderDemoteToHelperInvocation="; o << v.shaderDemoteToHelperInvocation; o << "\n";
 o << "shaderTerminateInvocation="; o << v.shaderTerminateInvocation; o << "\n";
 o << "subgroupSizeControl="; o << v.subgroupSizeControl; o << "\n";
 o << "computeFullSubgroups="; o << v.computeFullSubgroups; o << "\n";
 o << "synchronization2="; o << v.synchronization2; o << "\n";
 o << "textureCompressionASTC_HDR="; o << v.textureCompressionASTC_HDR; o << "\n";
 o << "shaderZeroInitializeWorkgroupMemory="; o << v.shaderZeroInitializeWorkgroupMemory; o << "\n";
 o << "dynamicRendering="; o << v.dynamicRendering; o << "\n";
 o << "shaderIntegerDotProduct="; o << v.shaderIntegerDotProduct; o << "\n";
 o << "maintenance4="; o << v.maintenance4; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDeviceIDProperties& v) {
 o << "[VkPhysicalDeviceIDProperties]\n";
 o << "deviceUUID="; for(auto x:v.deviceUUID) o << +x << ","; o << "\n";
 o << "driverUUID="; for(auto x:v.driverUUID) o << +x << ","; o << "\n";
 o << "deviceLUID="; for(auto x:v.deviceLUID) o << +x << ","; o << "\n";
 o << "deviceNodeMask="; o << v.deviceNodeMask; o << "\n";
 o << "deviceLUIDValid="; o << v.deviceLUIDValid; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDeviceDriverProperties& v) {
 o << "[VkPhysicalDeviceDriverProperties]\n";
 o << "driverID="; o << v.driverID; o << "\n";
 o << "driverName="; o << v.driverName; o << "\n";
 o << "driverInfo="; o << v.driverInfo; o << "\n";
 o << "conformanceVersion="; o << +v.conformanceVersion.major << "." << +v.conformanceVersion.minor << "." << +v.conformanceVersion.subminor << "." << +v.conformanceVersion.patch; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDeviceFloatControlsProperties& v) {
 o << "[VkPhysicalDeviceFloatControlsProperties]\n";
 o << "denormBehaviorIndependence="; o << v.denormBehaviorIndependence; o << "\n";
 o << "roundingModeIndependence="; o << v.roundingModeIndependence; o << "\n";
 o << "shaderSignedZeroInfNanPreserveFloat16="; o << v.shaderSignedZeroInfNanPreserveFloat16; o << "\n";
 o << "shaderSignedZeroInfNanPreserveFloat32="; o << v.shaderSignedZeroInfNanPreserveFloat32; o << "\n";
 o << "shaderSignedZeroInfNanPreserveFloat64="; o << v.shaderSignedZeroInfNanPreserveFloat64; o << "\n";
 o << "shaderDenormPreserveFloat16="; o << v.shaderDenormPreserveFloat16; o << "\n";
 o << "shaderDenormPreserveFloat32="; o << v.shaderDenormPreserveFloat32; o << "\n";
 o << "shaderDenormPreserveFloat64="; o << v.shaderDenormPreserveFloat64; o << "\n";
 o << "shaderDenormFlushToZeroFloat16="; o << v.shaderDenormFlushToZeroFloat16; o << "\n";
 o << "shaderDenormFlushToZeroFloat32="; o << v.shaderDenormFlushToZeroFloat32; o << "\n";
 o << "shaderDenormFlushToZeroFloat64="; o << v.shaderDenormFlushToZeroFloat64; o << "\n";
 o << "shaderRoundingModeRTEFloat16="; o << v.shaderRoundingModeRTEFloat16; o << "\n";
 o << "shaderRoundingModeRTEFloat32="; o << v.shaderRoundingModeRTEFloat32; o << "\n";
 o << "shaderRoundingModeRTEFloat64="; o << v.shaderRoundingModeRTEFloat64; o << "\n";
 o << "shaderRoundingModeRTZFloat16="; o << v.shaderRoundingModeRTZFloat16; o << "\n";
 o << "shaderRoundingModeRTZFloat32="; o << v.shaderRoundingModeRTZFloat32; o << "\n";
 o << "shaderRoundingModeRTZFloat64="; o << v.shaderRoundingModeRTZFloat64; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDeviceCustomBorderColorPropertiesEXT& v) {
 o << "[VkPhysicalDeviceCustomBorderColorPropertiesEXT]\n";
 o << "maxCustomBorderColorSamplers="; o << v.maxCustomBorderColorSamplers; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDeviceFragmentShaderInterlockFeaturesEXT& v) {
 o << "[VkPhysicalDeviceFragmentShaderInterlockFeaturesEXT]\n";
 o << "fragmentShaderSampleInterlock="; o << v.fragmentShaderSampleInterlock; o << "\n";
 o << "fragmentShaderPixelInterlock="; o << v.fragmentShaderPixelInterlock; o << "\n";
 o << "fragmentShaderShadingRateInterlock="; o << v.fragmentShaderShadingRateInterlock; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDeviceNonSeamlessCubeMapFeaturesEXT& v) {
 o << "[VkPhysicalDeviceNonSeamlessCubeMapFeaturesEXT]\n";
 o << "nonSeamlessCubeMap="; o << v.nonSeamlessCubeMap; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDeviceCustomBorderColorFeaturesEXT& v) {
 o << "[VkPhysicalDeviceCustomBorderColorFeaturesEXT]\n";
 o << "customBorderColors="; o << v.customBorderColors; o << "\n";
 o << "customBorderColorWithoutFormat="; o << v.customBorderColorWithoutFormat; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDeviceRobustness2FeaturesEXT& v) {
 o << "[VkPhysicalDeviceRobustness2FeaturesEXT]\n";
 o << "robustBufferAccess2="; o << v.robustBufferAccess2; o << "\n";
 o << "robustImageAccess2="; o << v.robustImageAccess2; o << "\n";
 o << "nullDescriptor="; o << v.nullDescriptor; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDevicePortabilitySubsetFeaturesKHR& v) {
 o << "[VkPhysicalDevicePortabilitySubsetFeaturesKHR]\n";
 o << "constantAlphaColorBlendFactors="; o << v.constantAlphaColorBlendFactors; o << "\n";
 o << "events="; o << v.events; o << "\n";
 o << "imageViewFormatReinterpretation="; o << v.imageViewFormatReinterpretation; o << "\n";
 o << "imageViewFormatSwizzle="; o << v.imageViewFormatSwizzle; o << "\n";
 o << "imageView2DOn3DImage="; o << v.imageView2DOn3DImage; o << "\n";
 o << "multisampleArrayImage="; o << v.multisampleArrayImage; o << "\n";
 o << "mutableComparisonSamplers="; o << v.mutableComparisonSamplers; o << "\n";
 o << "pointPolygons="; o << v.pointPolygons; o << "\n";
 o << "samplerMipLodBias="; o << v.samplerMipLodBias; o << "\n";
 o << "separateStencilMaskRef="; o << v.separateStencilMaskRef; o << "\n";
 o << "shaderSampleRateInterpolationFunctions="; o << v.shaderSampleRateInterpolationFunctions; o << "\n";
 o << "tessellationIsolines="; o << v.tessellationIsolines; o << "\n";
 o << "tessellationPointMode="; o << v.tessellationPointMode; o << "\n";
 o << "triangleFans="; o << v.triangleFans; o << "\n";
 o << "vertexAttributeAccessBeyondStride="; o << v.vertexAttributeAccessBeyondStride; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDeviceDynamicRenderingFeaturesKHR& v) {
 o << "[VkPhysicalDeviceDynamicRenderingFeaturesKHR]\n";
 o << "dynamicRendering="; o << v.dynamicRendering; o << "\n";
}
static void dump(std::ostream& o, const VkPhysicalDeviceShaderDemoteToHelperInvocationFeaturesEXT& v) {
 o << "[VkPhysicalDeviceShaderDemoteToHelperInvocationFeaturesEXT]\n";
 o << "shaderDemoteToHelperInvocation="; o << v.shaderDemoteToHelperInvocation; o << "\n";
}
static const char* rendererExtensions[]={"VK_EXT_custom_border_color","VK_EXT_debug_utils","VK_EXT_fragment_shader_interlock","VK_EXT_memory_budget","VK_EXT_non_seamless_cube_map","VK_EXT_robustness2","VK_EXT_shader_demote_to_helper_invocation","VK_EXT_shader_stencil_export","VK_KHR_bind_memory2","VK_KHR_dedicated_allocation","VK_KHR_driver_properties","VK_KHR_dynamic_rendering","VK_KHR_get_memory_requirements2","VK_KHR_get_physical_device_properties2","VK_KHR_image_format_list","VK_KHR_maintenance1","VK_KHR_maintenance4","VK_KHR_portability_enumeration","VK_KHR_portability_subset","VK_KHR_sampler_mirror_clamp_to_edge","VK_KHR_sampler_ycbcr_conversion","VK_KHR_shader_float_controls","VK_KHR_spirv_1_4","VK_KHR_surface","VK_KHR_swapchain"};
struct NamedFormat { const char* name; VkFormat value; };
static const NamedFormat probeFormats[]={
{"VK_FORMAT_A1B5G5R5_UNORM_PACK16",VK_FORMAT_A1B5G5R5_UNORM_PACK16},
{"VK_FORMAT_A1B5G5R5_UNORM_PACK16_KHR",VK_FORMAT_A1B5G5R5_UNORM_PACK16_KHR},
{"VK_FORMAT_A1R5G5B5_UNORM_PACK16",VK_FORMAT_A1R5G5B5_UNORM_PACK16},
{"VK_FORMAT_A2B10G10R10_SINT_PACK32",VK_FORMAT_A2B10G10R10_SINT_PACK32},
{"VK_FORMAT_A2B10G10R10_SNORM_PACK32",VK_FORMAT_A2B10G10R10_SNORM_PACK32},
{"VK_FORMAT_A2B10G10R10_SSCALED_PACK32",VK_FORMAT_A2B10G10R10_SSCALED_PACK32},
{"VK_FORMAT_A2B10G10R10_UINT_PACK32",VK_FORMAT_A2B10G10R10_UINT_PACK32},
{"VK_FORMAT_A2B10G10R10_UNORM_PACK32",VK_FORMAT_A2B10G10R10_UNORM_PACK32},
{"VK_FORMAT_A2B10G10R10_USCALED_PACK32",VK_FORMAT_A2B10G10R10_USCALED_PACK32},
{"VK_FORMAT_A2R10G10B10_SINT_PACK32",VK_FORMAT_A2R10G10B10_SINT_PACK32},
{"VK_FORMAT_A2R10G10B10_SNORM_PACK32",VK_FORMAT_A2R10G10B10_SNORM_PACK32},
{"VK_FORMAT_A2R10G10B10_SSCALED_PACK32",VK_FORMAT_A2R10G10B10_SSCALED_PACK32},
{"VK_FORMAT_A2R10G10B10_UINT_PACK32",VK_FORMAT_A2R10G10B10_UINT_PACK32},
{"VK_FORMAT_A2R10G10B10_UNORM_PACK32",VK_FORMAT_A2R10G10B10_UNORM_PACK32},
{"VK_FORMAT_A2R10G10B10_USCALED_PACK32",VK_FORMAT_A2R10G10B10_USCALED_PACK32},
{"VK_FORMAT_A4B4G4R4_UNORM_PACK16",VK_FORMAT_A4B4G4R4_UNORM_PACK16},
{"VK_FORMAT_A4B4G4R4_UNORM_PACK16_EXT",VK_FORMAT_A4B4G4R4_UNORM_PACK16_EXT},
{"VK_FORMAT_A4R4G4B4_UNORM_PACK16",VK_FORMAT_A4R4G4B4_UNORM_PACK16},
{"VK_FORMAT_A4R4G4B4_UNORM_PACK16_EXT",VK_FORMAT_A4R4G4B4_UNORM_PACK16_EXT},
{"VK_FORMAT_A8B8G8R8_SINT_PACK32",VK_FORMAT_A8B8G8R8_SINT_PACK32},
{"VK_FORMAT_A8B8G8R8_SNORM_PACK32",VK_FORMAT_A8B8G8R8_SNORM_PACK32},
{"VK_FORMAT_A8B8G8R8_SRGB_PACK32",VK_FORMAT_A8B8G8R8_SRGB_PACK32},
{"VK_FORMAT_A8B8G8R8_SSCALED_PACK32",VK_FORMAT_A8B8G8R8_SSCALED_PACK32},
{"VK_FORMAT_A8B8G8R8_UINT_PACK32",VK_FORMAT_A8B8G8R8_UINT_PACK32},
{"VK_FORMAT_A8B8G8R8_UNORM_PACK32",VK_FORMAT_A8B8G8R8_UNORM_PACK32},
{"VK_FORMAT_A8B8G8R8_USCALED_PACK32",VK_FORMAT_A8B8G8R8_USCALED_PACK32},
{"VK_FORMAT_A8_UNORM",VK_FORMAT_A8_UNORM},
{"VK_FORMAT_A8_UNORM_KHR",VK_FORMAT_A8_UNORM_KHR},
{"VK_FORMAT_ASTC_10x10_SFLOAT_BLOCK",VK_FORMAT_ASTC_10x10_SFLOAT_BLOCK},
{"VK_FORMAT_ASTC_10x10_SFLOAT_BLOCK_EXT",VK_FORMAT_ASTC_10x10_SFLOAT_BLOCK_EXT},
{"VK_FORMAT_ASTC_10x10_SRGB_BLOCK",VK_FORMAT_ASTC_10x10_SRGB_BLOCK},
{"VK_FORMAT_ASTC_10x10_UNORM_BLOCK",VK_FORMAT_ASTC_10x10_UNORM_BLOCK},
{"VK_FORMAT_ASTC_10x5_SFLOAT_BLOCK",VK_FORMAT_ASTC_10x5_SFLOAT_BLOCK},
{"VK_FORMAT_ASTC_10x5_SFLOAT_BLOCK_EXT",VK_FORMAT_ASTC_10x5_SFLOAT_BLOCK_EXT},
{"VK_FORMAT_ASTC_10x5_SRGB_BLOCK",VK_FORMAT_ASTC_10x5_SRGB_BLOCK},
{"VK_FORMAT_ASTC_10x5_UNORM_BLOCK",VK_FORMAT_ASTC_10x5_UNORM_BLOCK},
{"VK_FORMAT_ASTC_10x6_SFLOAT_BLOCK",VK_FORMAT_ASTC_10x6_SFLOAT_BLOCK},
{"VK_FORMAT_ASTC_10x6_SFLOAT_BLOCK_EXT",VK_FORMAT_ASTC_10x6_SFLOAT_BLOCK_EXT},
{"VK_FORMAT_ASTC_10x6_SRGB_BLOCK",VK_FORMAT_ASTC_10x6_SRGB_BLOCK},
{"VK_FORMAT_ASTC_10x6_UNORM_BLOCK",VK_FORMAT_ASTC_10x6_UNORM_BLOCK},
{"VK_FORMAT_ASTC_10x8_SFLOAT_BLOCK",VK_FORMAT_ASTC_10x8_SFLOAT_BLOCK},
{"VK_FORMAT_ASTC_10x8_SFLOAT_BLOCK_EXT",VK_FORMAT_ASTC_10x8_SFLOAT_BLOCK_EXT},
{"VK_FORMAT_ASTC_10x8_SRGB_BLOCK",VK_FORMAT_ASTC_10x8_SRGB_BLOCK},
{"VK_FORMAT_ASTC_10x8_UNORM_BLOCK",VK_FORMAT_ASTC_10x8_UNORM_BLOCK},
{"VK_FORMAT_ASTC_12x10_SFLOAT_BLOCK",VK_FORMAT_ASTC_12x10_SFLOAT_BLOCK},
{"VK_FORMAT_ASTC_12x10_SFLOAT_BLOCK_EXT",VK_FORMAT_ASTC_12x10_SFLOAT_BLOCK_EXT},
{"VK_FORMAT_ASTC_12x10_SRGB_BLOCK",VK_FORMAT_ASTC_12x10_SRGB_BLOCK},
{"VK_FORMAT_ASTC_12x10_UNORM_BLOCK",VK_FORMAT_ASTC_12x10_UNORM_BLOCK},
{"VK_FORMAT_ASTC_12x12_SFLOAT_BLOCK",VK_FORMAT_ASTC_12x12_SFLOAT_BLOCK},
{"VK_FORMAT_ASTC_12x12_SFLOAT_BLOCK_EXT",VK_FORMAT_ASTC_12x12_SFLOAT_BLOCK_EXT},
{"VK_FORMAT_ASTC_12x12_SRGB_BLOCK",VK_FORMAT_ASTC_12x12_SRGB_BLOCK},
{"VK_FORMAT_ASTC_12x12_UNORM_BLOCK",VK_FORMAT_ASTC_12x12_UNORM_BLOCK},
{"VK_FORMAT_ASTC_4x4_SFLOAT_BLOCK",VK_FORMAT_ASTC_4x4_SFLOAT_BLOCK},
{"VK_FORMAT_ASTC_4x4_SFLOAT_BLOCK_EXT",VK_FORMAT_ASTC_4x4_SFLOAT_BLOCK_EXT},
{"VK_FORMAT_ASTC_4x4_SRGB_BLOCK",VK_FORMAT_ASTC_4x4_SRGB_BLOCK},
{"VK_FORMAT_ASTC_4x4_UNORM_BLOCK",VK_FORMAT_ASTC_4x4_UNORM_BLOCK},
{"VK_FORMAT_ASTC_5x4_SFLOAT_BLOCK",VK_FORMAT_ASTC_5x4_SFLOAT_BLOCK},
{"VK_FORMAT_ASTC_5x4_SFLOAT_BLOCK_EXT",VK_FORMAT_ASTC_5x4_SFLOAT_BLOCK_EXT},
{"VK_FORMAT_ASTC_5x4_SRGB_BLOCK",VK_FORMAT_ASTC_5x4_SRGB_BLOCK},
{"VK_FORMAT_ASTC_5x4_UNORM_BLOCK",VK_FORMAT_ASTC_5x4_UNORM_BLOCK},
{"VK_FORMAT_ASTC_5x5_SFLOAT_BLOCK",VK_FORMAT_ASTC_5x5_SFLOAT_BLOCK},
{"VK_FORMAT_ASTC_5x5_SFLOAT_BLOCK_EXT",VK_FORMAT_ASTC_5x5_SFLOAT_BLOCK_EXT},
{"VK_FORMAT_ASTC_5x5_SRGB_BLOCK",VK_FORMAT_ASTC_5x5_SRGB_BLOCK},
{"VK_FORMAT_ASTC_5x5_UNORM_BLOCK",VK_FORMAT_ASTC_5x5_UNORM_BLOCK},
{"VK_FORMAT_ASTC_6x5_SFLOAT_BLOCK",VK_FORMAT_ASTC_6x5_SFLOAT_BLOCK},
{"VK_FORMAT_ASTC_6x5_SFLOAT_BLOCK_EXT",VK_FORMAT_ASTC_6x5_SFLOAT_BLOCK_EXT},
{"VK_FORMAT_ASTC_6x5_SRGB_BLOCK",VK_FORMAT_ASTC_6x5_SRGB_BLOCK},
{"VK_FORMAT_ASTC_6x5_UNORM_BLOCK",VK_FORMAT_ASTC_6x5_UNORM_BLOCK},
{"VK_FORMAT_ASTC_6x6_SFLOAT_BLOCK",VK_FORMAT_ASTC_6x6_SFLOAT_BLOCK},
{"VK_FORMAT_ASTC_6x6_SFLOAT_BLOCK_EXT",VK_FORMAT_ASTC_6x6_SFLOAT_BLOCK_EXT},
{"VK_FORMAT_ASTC_6x6_SRGB_BLOCK",VK_FORMAT_ASTC_6x6_SRGB_BLOCK},
{"VK_FORMAT_ASTC_6x6_UNORM_BLOCK",VK_FORMAT_ASTC_6x6_UNORM_BLOCK},
{"VK_FORMAT_ASTC_8x5_SFLOAT_BLOCK",VK_FORMAT_ASTC_8x5_SFLOAT_BLOCK},
{"VK_FORMAT_ASTC_8x5_SFLOAT_BLOCK_EXT",VK_FORMAT_ASTC_8x5_SFLOAT_BLOCK_EXT},
{"VK_FORMAT_ASTC_8x5_SRGB_BLOCK",VK_FORMAT_ASTC_8x5_SRGB_BLOCK},
{"VK_FORMAT_ASTC_8x5_UNORM_BLOCK",VK_FORMAT_ASTC_8x5_UNORM_BLOCK},
{"VK_FORMAT_ASTC_8x6_SFLOAT_BLOCK",VK_FORMAT_ASTC_8x6_SFLOAT_BLOCK},
{"VK_FORMAT_ASTC_8x6_SFLOAT_BLOCK_EXT",VK_FORMAT_ASTC_8x6_SFLOAT_BLOCK_EXT},
{"VK_FORMAT_ASTC_8x6_SRGB_BLOCK",VK_FORMAT_ASTC_8x6_SRGB_BLOCK},
{"VK_FORMAT_ASTC_8x6_UNORM_BLOCK",VK_FORMAT_ASTC_8x6_UNORM_BLOCK},
{"VK_FORMAT_ASTC_8x8_SFLOAT_BLOCK",VK_FORMAT_ASTC_8x8_SFLOAT_BLOCK},
{"VK_FORMAT_ASTC_8x8_SFLOAT_BLOCK_EXT",VK_FORMAT_ASTC_8x8_SFLOAT_BLOCK_EXT},
{"VK_FORMAT_ASTC_8x8_SRGB_BLOCK",VK_FORMAT_ASTC_8x8_SRGB_BLOCK},
{"VK_FORMAT_ASTC_8x8_UNORM_BLOCK",VK_FORMAT_ASTC_8x8_UNORM_BLOCK},
{"VK_FORMAT_B10G11R11_UFLOAT_PACK32",VK_FORMAT_B10G11R11_UFLOAT_PACK32},
{"VK_FORMAT_B10X6G10X6R10X6G10X6_422_UNORM_4PACK16",VK_FORMAT_B10X6G10X6R10X6G10X6_422_UNORM_4PACK16},
{"VK_FORMAT_B10X6G10X6R10X6G10X6_422_UNORM_4PACK16_KHR",VK_FORMAT_B10X6G10X6R10X6G10X6_422_UNORM_4PACK16_KHR},
{"VK_FORMAT_B12X4G12X4R12X4G12X4_422_UNORM_4PACK16",VK_FORMAT_B12X4G12X4R12X4G12X4_422_UNORM_4PACK16},
{"VK_FORMAT_B12X4G12X4R12X4G12X4_422_UNORM_4PACK16_KHR",VK_FORMAT_B12X4G12X4R12X4G12X4_422_UNORM_4PACK16_KHR},
{"VK_FORMAT_B16G16R16G16_422_UNORM",VK_FORMAT_B16G16R16G16_422_UNORM},
{"VK_FORMAT_B16G16R16G16_422_UNORM_KHR",VK_FORMAT_B16G16R16G16_422_UNORM_KHR},
{"VK_FORMAT_B4G4R4A4_UNORM_PACK16",VK_FORMAT_B4G4R4A4_UNORM_PACK16},
{"VK_FORMAT_B5G5R5A1_UNORM_PACK16",VK_FORMAT_B5G5R5A1_UNORM_PACK16},
{"VK_FORMAT_B5G6R5_UNORM_PACK16",VK_FORMAT_B5G6R5_UNORM_PACK16},
{"VK_FORMAT_B8G8R8A8_SINT",VK_FORMAT_B8G8R8A8_SINT},
{"VK_FORMAT_B8G8R8A8_SNORM",VK_FORMAT_B8G8R8A8_SNORM},
{"VK_FORMAT_B8G8R8A8_SRGB",VK_FORMAT_B8G8R8A8_SRGB},
{"VK_FORMAT_B8G8R8A8_SSCALED",VK_FORMAT_B8G8R8A8_SSCALED},
{"VK_FORMAT_B8G8R8A8_UINT",VK_FORMAT_B8G8R8A8_UINT},
{"VK_FORMAT_B8G8R8A8_UNORM",VK_FORMAT_B8G8R8A8_UNORM},
{"VK_FORMAT_B8G8R8A8_USCALED",VK_FORMAT_B8G8R8A8_USCALED},
{"VK_FORMAT_B8G8R8G8_422_UNORM",VK_FORMAT_B8G8R8G8_422_UNORM},
{"VK_FORMAT_B8G8R8G8_422_UNORM_KHR",VK_FORMAT_B8G8R8G8_422_UNORM_KHR},
{"VK_FORMAT_B8G8R8_SINT",VK_FORMAT_B8G8R8_SINT},
{"VK_FORMAT_B8G8R8_SNORM",VK_FORMAT_B8G8R8_SNORM},
{"VK_FORMAT_B8G8R8_SRGB",VK_FORMAT_B8G8R8_SRGB},
{"VK_FORMAT_B8G8R8_SSCALED",VK_FORMAT_B8G8R8_SSCALED},
{"VK_FORMAT_B8G8R8_UINT",VK_FORMAT_B8G8R8_UINT},
{"VK_FORMAT_B8G8R8_UNORM",VK_FORMAT_B8G8R8_UNORM},
{"VK_FORMAT_B8G8R8_USCALED",VK_FORMAT_B8G8R8_USCALED},
{"VK_FORMAT_BC1_RGBA_SRGB_BLOCK",VK_FORMAT_BC1_RGBA_SRGB_BLOCK},
{"VK_FORMAT_BC1_RGBA_UNORM_BLOCK",VK_FORMAT_BC1_RGBA_UNORM_BLOCK},
{"VK_FORMAT_BC1_RGB_SRGB_BLOCK",VK_FORMAT_BC1_RGB_SRGB_BLOCK},
{"VK_FORMAT_BC1_RGB_UNORM_BLOCK",VK_FORMAT_BC1_RGB_UNORM_BLOCK},
{"VK_FORMAT_BC2_SRGB_BLOCK",VK_FORMAT_BC2_SRGB_BLOCK},
{"VK_FORMAT_BC2_UNORM_BLOCK",VK_FORMAT_BC2_UNORM_BLOCK},
{"VK_FORMAT_BC3_SRGB_BLOCK",VK_FORMAT_BC3_SRGB_BLOCK},
{"VK_FORMAT_BC3_UNORM_BLOCK",VK_FORMAT_BC3_UNORM_BLOCK},
{"VK_FORMAT_BC4_SNORM_BLOCK",VK_FORMAT_BC4_SNORM_BLOCK},
{"VK_FORMAT_BC4_UNORM_BLOCK",VK_FORMAT_BC4_UNORM_BLOCK},
{"VK_FORMAT_BC5_SNORM_BLOCK",VK_FORMAT_BC5_SNORM_BLOCK},
{"VK_FORMAT_BC5_UNORM_BLOCK",VK_FORMAT_BC5_UNORM_BLOCK},
{"VK_FORMAT_BC6H_SFLOAT_BLOCK",VK_FORMAT_BC6H_SFLOAT_BLOCK},
{"VK_FORMAT_BC6H_UFLOAT_BLOCK",VK_FORMAT_BC6H_UFLOAT_BLOCK},
{"VK_FORMAT_BC7_SRGB_BLOCK",VK_FORMAT_BC7_SRGB_BLOCK},
{"VK_FORMAT_BC7_UNORM_BLOCK",VK_FORMAT_BC7_UNORM_BLOCK},
{"VK_FORMAT_D16_UNORM",VK_FORMAT_D16_UNORM},
{"VK_FORMAT_D16_UNORM_S8_UINT",VK_FORMAT_D16_UNORM_S8_UINT},
{"VK_FORMAT_D24_UNORM_S8_UINT",VK_FORMAT_D24_UNORM_S8_UINT},
{"VK_FORMAT_D32_SFLOAT",VK_FORMAT_D32_SFLOAT},
{"VK_FORMAT_D32_SFLOAT_S8_UINT",VK_FORMAT_D32_SFLOAT_S8_UINT},
{"VK_FORMAT_E5B9G9R9_UFLOAT_PACK32",VK_FORMAT_E5B9G9R9_UFLOAT_PACK32},
{"VK_FORMAT_EAC_R11G11_SNORM_BLOCK",VK_FORMAT_EAC_R11G11_SNORM_BLOCK},
{"VK_FORMAT_EAC_R11G11_UNORM_BLOCK",VK_FORMAT_EAC_R11G11_UNORM_BLOCK},
{"VK_FORMAT_EAC_R11_SNORM_BLOCK",VK_FORMAT_EAC_R11_SNORM_BLOCK},
{"VK_FORMAT_EAC_R11_UNORM_BLOCK",VK_FORMAT_EAC_R11_UNORM_BLOCK},
{"VK_FORMAT_ETC2_R8G8B8A1_SRGB_BLOCK",VK_FORMAT_ETC2_R8G8B8A1_SRGB_BLOCK},
{"VK_FORMAT_ETC2_R8G8B8A1_UNORM_BLOCK",VK_FORMAT_ETC2_R8G8B8A1_UNORM_BLOCK},
{"VK_FORMAT_ETC2_R8G8B8A8_SRGB_BLOCK",VK_FORMAT_ETC2_R8G8B8A8_SRGB_BLOCK},
{"VK_FORMAT_ETC2_R8G8B8A8_UNORM_BLOCK",VK_FORMAT_ETC2_R8G8B8A8_UNORM_BLOCK},
{"VK_FORMAT_ETC2_R8G8B8_SRGB_BLOCK",VK_FORMAT_ETC2_R8G8B8_SRGB_BLOCK},
{"VK_FORMAT_ETC2_R8G8B8_UNORM_BLOCK",VK_FORMAT_ETC2_R8G8B8_UNORM_BLOCK},
{"VK_FORMAT_G10X6B10X6G10X6R10X6_422_UNORM_4PACK16",VK_FORMAT_G10X6B10X6G10X6R10X6_422_UNORM_4PACK16},
{"VK_FORMAT_G10X6B10X6G10X6R10X6_422_UNORM_4PACK16_KHR",VK_FORMAT_G10X6B10X6G10X6R10X6_422_UNORM_4PACK16_KHR},
{"VK_FORMAT_G10X6_B10X6R10X6_2PLANE_420_UNORM_3PACK16",VK_FORMAT_G10X6_B10X6R10X6_2PLANE_420_UNORM_3PACK16},
{"VK_FORMAT_G10X6_B10X6R10X6_2PLANE_420_UNORM_3PACK16_KHR",VK_FORMAT_G10X6_B10X6R10X6_2PLANE_420_UNORM_3PACK16_KHR},
{"VK_FORMAT_G10X6_B10X6R10X6_2PLANE_422_UNORM_3PACK16",VK_FORMAT_G10X6_B10X6R10X6_2PLANE_422_UNORM_3PACK16},
{"VK_FORMAT_G10X6_B10X6R10X6_2PLANE_422_UNORM_3PACK16_KHR",VK_FORMAT_G10X6_B10X6R10X6_2PLANE_422_UNORM_3PACK16_KHR},
{"VK_FORMAT_G10X6_B10X6R10X6_2PLANE_444_UNORM_3PACK16",VK_FORMAT_G10X6_B10X6R10X6_2PLANE_444_UNORM_3PACK16},
{"VK_FORMAT_G10X6_B10X6R10X6_2PLANE_444_UNORM_3PACK16_EXT",VK_FORMAT_G10X6_B10X6R10X6_2PLANE_444_UNORM_3PACK16_EXT},
{"VK_FORMAT_G10X6_B10X6_R10X6_3PLANE_420_UNORM_3PACK16",VK_FORMAT_G10X6_B10X6_R10X6_3PLANE_420_UNORM_3PACK16},
{"VK_FORMAT_G10X6_B10X6_R10X6_3PLANE_420_UNORM_3PACK16_KHR",VK_FORMAT_G10X6_B10X6_R10X6_3PLANE_420_UNORM_3PACK16_KHR},
{"VK_FORMAT_G10X6_B10X6_R10X6_3PLANE_422_UNORM_3PACK16",VK_FORMAT_G10X6_B10X6_R10X6_3PLANE_422_UNORM_3PACK16},
{"VK_FORMAT_G10X6_B10X6_R10X6_3PLANE_422_UNORM_3PACK16_KHR",VK_FORMAT_G10X6_B10X6_R10X6_3PLANE_422_UNORM_3PACK16_KHR},
{"VK_FORMAT_G10X6_B10X6_R10X6_3PLANE_444_UNORM_3PACK16",VK_FORMAT_G10X6_B10X6_R10X6_3PLANE_444_UNORM_3PACK16},
{"VK_FORMAT_G10X6_B10X6_R10X6_3PLANE_444_UNORM_3PACK16_KHR",VK_FORMAT_G10X6_B10X6_R10X6_3PLANE_444_UNORM_3PACK16_KHR},
{"VK_FORMAT_G12X4B12X4G12X4R12X4_422_UNORM_4PACK16",VK_FORMAT_G12X4B12X4G12X4R12X4_422_UNORM_4PACK16},
{"VK_FORMAT_G12X4B12X4G12X4R12X4_422_UNORM_4PACK16_KHR",VK_FORMAT_G12X4B12X4G12X4R12X4_422_UNORM_4PACK16_KHR},
{"VK_FORMAT_G12X4_B12X4R12X4_2PLANE_420_UNORM_3PACK16",VK_FORMAT_G12X4_B12X4R12X4_2PLANE_420_UNORM_3PACK16},
{"VK_FORMAT_G12X4_B12X4R12X4_2PLANE_420_UNORM_3PACK16_KHR",VK_FORMAT_G12X4_B12X4R12X4_2PLANE_420_UNORM_3PACK16_KHR},
{"VK_FORMAT_G12X4_B12X4R12X4_2PLANE_422_UNORM_3PACK16",VK_FORMAT_G12X4_B12X4R12X4_2PLANE_422_UNORM_3PACK16},
{"VK_FORMAT_G12X4_B12X4R12X4_2PLANE_422_UNORM_3PACK16_KHR",VK_FORMAT_G12X4_B12X4R12X4_2PLANE_422_UNORM_3PACK16_KHR},
{"VK_FORMAT_G12X4_B12X4R12X4_2PLANE_444_UNORM_3PACK16",VK_FORMAT_G12X4_B12X4R12X4_2PLANE_444_UNORM_3PACK16},
{"VK_FORMAT_G12X4_B12X4R12X4_2PLANE_444_UNORM_3PACK16_EXT",VK_FORMAT_G12X4_B12X4R12X4_2PLANE_444_UNORM_3PACK16_EXT},
{"VK_FORMAT_G12X4_B12X4_R12X4_3PLANE_420_UNORM_3PACK16",VK_FORMAT_G12X4_B12X4_R12X4_3PLANE_420_UNORM_3PACK16},
{"VK_FORMAT_G12X4_B12X4_R12X4_3PLANE_420_UNORM_3PACK16_KHR",VK_FORMAT_G12X4_B12X4_R12X4_3PLANE_420_UNORM_3PACK16_KHR},
{"VK_FORMAT_G12X4_B12X4_R12X4_3PLANE_422_UNORM_3PACK16",VK_FORMAT_G12X4_B12X4_R12X4_3PLANE_422_UNORM_3PACK16},
{"VK_FORMAT_G12X4_B12X4_R12X4_3PLANE_422_UNORM_3PACK16_KHR",VK_FORMAT_G12X4_B12X4_R12X4_3PLANE_422_UNORM_3PACK16_KHR},
{"VK_FORMAT_G12X4_B12X4_R12X4_3PLANE_444_UNORM_3PACK16",VK_FORMAT_G12X4_B12X4_R12X4_3PLANE_444_UNORM_3PACK16},
{"VK_FORMAT_G12X4_B12X4_R12X4_3PLANE_444_UNORM_3PACK16_KHR",VK_FORMAT_G12X4_B12X4_R12X4_3PLANE_444_UNORM_3PACK16_KHR},
{"VK_FORMAT_G16B16G16R16_422_UNORM",VK_FORMAT_G16B16G16R16_422_UNORM},
{"VK_FORMAT_G16B16G16R16_422_UNORM_KHR",VK_FORMAT_G16B16G16R16_422_UNORM_KHR},
{"VK_FORMAT_G16_B16R16_2PLANE_420_UNORM",VK_FORMAT_G16_B16R16_2PLANE_420_UNORM},
{"VK_FORMAT_G16_B16R16_2PLANE_420_UNORM_KHR",VK_FORMAT_G16_B16R16_2PLANE_420_UNORM_KHR},
{"VK_FORMAT_G16_B16R16_2PLANE_422_UNORM",VK_FORMAT_G16_B16R16_2PLANE_422_UNORM},
{"VK_FORMAT_G16_B16R16_2PLANE_422_UNORM_KHR",VK_FORMAT_G16_B16R16_2PLANE_422_UNORM_KHR},
{"VK_FORMAT_G16_B16R16_2PLANE_444_UNORM",VK_FORMAT_G16_B16R16_2PLANE_444_UNORM},
{"VK_FORMAT_G16_B16R16_2PLANE_444_UNORM_EXT",VK_FORMAT_G16_B16R16_2PLANE_444_UNORM_EXT},
{"VK_FORMAT_G16_B16_R16_3PLANE_420_UNORM",VK_FORMAT_G16_B16_R16_3PLANE_420_UNORM},
{"VK_FORMAT_G16_B16_R16_3PLANE_420_UNORM_KHR",VK_FORMAT_G16_B16_R16_3PLANE_420_UNORM_KHR},
{"VK_FORMAT_G16_B16_R16_3PLANE_422_UNORM",VK_FORMAT_G16_B16_R16_3PLANE_422_UNORM},
{"VK_FORMAT_G16_B16_R16_3PLANE_422_UNORM_KHR",VK_FORMAT_G16_B16_R16_3PLANE_422_UNORM_KHR},
{"VK_FORMAT_G16_B16_R16_3PLANE_444_UNORM",VK_FORMAT_G16_B16_R16_3PLANE_444_UNORM},
{"VK_FORMAT_G16_B16_R16_3PLANE_444_UNORM_KHR",VK_FORMAT_G16_B16_R16_3PLANE_444_UNORM_KHR},
{"VK_FORMAT_G8B8G8R8_422_UNORM",VK_FORMAT_G8B8G8R8_422_UNORM},
{"VK_FORMAT_G8B8G8R8_422_UNORM_KHR",VK_FORMAT_G8B8G8R8_422_UNORM_KHR},
{"VK_FORMAT_G8_B8R8_2PLANE_420_UNORM",VK_FORMAT_G8_B8R8_2PLANE_420_UNORM},
{"VK_FORMAT_G8_B8R8_2PLANE_420_UNORM_KHR",VK_FORMAT_G8_B8R8_2PLANE_420_UNORM_KHR},
{"VK_FORMAT_G8_B8R8_2PLANE_422_UNORM",VK_FORMAT_G8_B8R8_2PLANE_422_UNORM},
{"VK_FORMAT_G8_B8R8_2PLANE_422_UNORM_KHR",VK_FORMAT_G8_B8R8_2PLANE_422_UNORM_KHR},
{"VK_FORMAT_G8_B8R8_2PLANE_444_UNORM",VK_FORMAT_G8_B8R8_2PLANE_444_UNORM},
{"VK_FORMAT_G8_B8R8_2PLANE_444_UNORM_EXT",VK_FORMAT_G8_B8R8_2PLANE_444_UNORM_EXT},
{"VK_FORMAT_G8_B8_R8_3PLANE_420_UNORM",VK_FORMAT_G8_B8_R8_3PLANE_420_UNORM},
{"VK_FORMAT_G8_B8_R8_3PLANE_420_UNORM_KHR",VK_FORMAT_G8_B8_R8_3PLANE_420_UNORM_KHR},
{"VK_FORMAT_G8_B8_R8_3PLANE_422_UNORM",VK_FORMAT_G8_B8_R8_3PLANE_422_UNORM},
{"VK_FORMAT_G8_B8_R8_3PLANE_422_UNORM_KHR",VK_FORMAT_G8_B8_R8_3PLANE_422_UNORM_KHR},
{"VK_FORMAT_G8_B8_R8_3PLANE_444_UNORM",VK_FORMAT_G8_B8_R8_3PLANE_444_UNORM},
{"VK_FORMAT_G8_B8_R8_3PLANE_444_UNORM_KHR",VK_FORMAT_G8_B8_R8_3PLANE_444_UNORM_KHR},
{"VK_FORMAT_PVRTC1_2BPP_SRGB_BLOCK_IMG",VK_FORMAT_PVRTC1_2BPP_SRGB_BLOCK_IMG},
{"VK_FORMAT_PVRTC1_2BPP_UNORM_BLOCK_IMG",VK_FORMAT_PVRTC1_2BPP_UNORM_BLOCK_IMG},
{"VK_FORMAT_PVRTC1_4BPP_SRGB_BLOCK_IMG",VK_FORMAT_PVRTC1_4BPP_SRGB_BLOCK_IMG},
{"VK_FORMAT_PVRTC1_4BPP_UNORM_BLOCK_IMG",VK_FORMAT_PVRTC1_4BPP_UNORM_BLOCK_IMG},
{"VK_FORMAT_PVRTC2_2BPP_SRGB_BLOCK_IMG",VK_FORMAT_PVRTC2_2BPP_SRGB_BLOCK_IMG},
{"VK_FORMAT_PVRTC2_2BPP_UNORM_BLOCK_IMG",VK_FORMAT_PVRTC2_2BPP_UNORM_BLOCK_IMG},
{"VK_FORMAT_PVRTC2_4BPP_SRGB_BLOCK_IMG",VK_FORMAT_PVRTC2_4BPP_SRGB_BLOCK_IMG},
{"VK_FORMAT_PVRTC2_4BPP_UNORM_BLOCK_IMG",VK_FORMAT_PVRTC2_4BPP_UNORM_BLOCK_IMG},
{"VK_FORMAT_R10X6G10X6B10X6A10X6_UNORM_4PACK16",VK_FORMAT_R10X6G10X6B10X6A10X6_UNORM_4PACK16},
{"VK_FORMAT_R10X6G10X6B10X6A10X6_UNORM_4PACK16_KHR",VK_FORMAT_R10X6G10X6B10X6A10X6_UNORM_4PACK16_KHR},
{"VK_FORMAT_R10X6G10X6_UNORM_2PACK16",VK_FORMAT_R10X6G10X6_UNORM_2PACK16},
{"VK_FORMAT_R10X6G10X6_UNORM_2PACK16_KHR",VK_FORMAT_R10X6G10X6_UNORM_2PACK16_KHR},
{"VK_FORMAT_R10X6_UNORM_PACK16",VK_FORMAT_R10X6_UNORM_PACK16},
{"VK_FORMAT_R10X6_UNORM_PACK16_KHR",VK_FORMAT_R10X6_UNORM_PACK16_KHR},
{"VK_FORMAT_R12X4G12X4B12X4A12X4_UNORM_4PACK16",VK_FORMAT_R12X4G12X4B12X4A12X4_UNORM_4PACK16},
{"VK_FORMAT_R12X4G12X4B12X4A12X4_UNORM_4PACK16_KHR",VK_FORMAT_R12X4G12X4B12X4A12X4_UNORM_4PACK16_KHR},
{"VK_FORMAT_R12X4G12X4_UNORM_2PACK16",VK_FORMAT_R12X4G12X4_UNORM_2PACK16},
{"VK_FORMAT_R12X4G12X4_UNORM_2PACK16_KHR",VK_FORMAT_R12X4G12X4_UNORM_2PACK16_KHR},
{"VK_FORMAT_R12X4_UNORM_PACK16",VK_FORMAT_R12X4_UNORM_PACK16},
{"VK_FORMAT_R12X4_UNORM_PACK16_KHR",VK_FORMAT_R12X4_UNORM_PACK16_KHR},
{"VK_FORMAT_R16G16B16A16_SFLOAT",VK_FORMAT_R16G16B16A16_SFLOAT},
{"VK_FORMAT_R16G16B16A16_SINT",VK_FORMAT_R16G16B16A16_SINT},
{"VK_FORMAT_R16G16B16A16_SNORM",VK_FORMAT_R16G16B16A16_SNORM},
{"VK_FORMAT_R16G16B16A16_SSCALED",VK_FORMAT_R16G16B16A16_SSCALED},
{"VK_FORMAT_R16G16B16A16_UINT",VK_FORMAT_R16G16B16A16_UINT},
{"VK_FORMAT_R16G16B16A16_UNORM",VK_FORMAT_R16G16B16A16_UNORM},
{"VK_FORMAT_R16G16B16A16_USCALED",VK_FORMAT_R16G16B16A16_USCALED},
{"VK_FORMAT_R16G16B16_SFLOAT",VK_FORMAT_R16G16B16_SFLOAT},
{"VK_FORMAT_R16G16B16_SINT",VK_FORMAT_R16G16B16_SINT},
{"VK_FORMAT_R16G16B16_SNORM",VK_FORMAT_R16G16B16_SNORM},
{"VK_FORMAT_R16G16B16_SSCALED",VK_FORMAT_R16G16B16_SSCALED},
{"VK_FORMAT_R16G16B16_UINT",VK_FORMAT_R16G16B16_UINT},
{"VK_FORMAT_R16G16B16_UNORM",VK_FORMAT_R16G16B16_UNORM},
{"VK_FORMAT_R16G16B16_USCALED",VK_FORMAT_R16G16B16_USCALED},
{"VK_FORMAT_R16G16_S10_5_NV",VK_FORMAT_R16G16_S10_5_NV},
{"VK_FORMAT_R16G16_SFIXED5_NV",VK_FORMAT_R16G16_SFIXED5_NV},
{"VK_FORMAT_R16G16_SFLOAT",VK_FORMAT_R16G16_SFLOAT},
{"VK_FORMAT_R16G16_SINT",VK_FORMAT_R16G16_SINT},
{"VK_FORMAT_R16G16_SNORM",VK_FORMAT_R16G16_SNORM},
{"VK_FORMAT_R16G16_SSCALED",VK_FORMAT_R16G16_SSCALED},
{"VK_FORMAT_R16G16_UINT",VK_FORMAT_R16G16_UINT},
{"VK_FORMAT_R16G16_UNORM",VK_FORMAT_R16G16_UNORM},
{"VK_FORMAT_R16G16_USCALED",VK_FORMAT_R16G16_USCALED},
{"VK_FORMAT_R16_SFLOAT",VK_FORMAT_R16_SFLOAT},
{"VK_FORMAT_R16_SINT",VK_FORMAT_R16_SINT},
{"VK_FORMAT_R16_SNORM",VK_FORMAT_R16_SNORM},
{"VK_FORMAT_R16_SSCALED",VK_FORMAT_R16_SSCALED},
{"VK_FORMAT_R16_UINT",VK_FORMAT_R16_UINT},
{"VK_FORMAT_R16_UNORM",VK_FORMAT_R16_UNORM},
{"VK_FORMAT_R16_USCALED",VK_FORMAT_R16_USCALED},
{"VK_FORMAT_R32G32B32A32_SFLOAT",VK_FORMAT_R32G32B32A32_SFLOAT},
{"VK_FORMAT_R32G32B32A32_SINT",VK_FORMAT_R32G32B32A32_SINT},
{"VK_FORMAT_R32G32B32A32_UINT",VK_FORMAT_R32G32B32A32_UINT},
{"VK_FORMAT_R32G32B32_SFLOAT",VK_FORMAT_R32G32B32_SFLOAT},
{"VK_FORMAT_R32G32B32_SINT",VK_FORMAT_R32G32B32_SINT},
{"VK_FORMAT_R32G32B32_UINT",VK_FORMAT_R32G32B32_UINT},
{"VK_FORMAT_R32G32_SFLOAT",VK_FORMAT_R32G32_SFLOAT},
{"VK_FORMAT_R32G32_SINT",VK_FORMAT_R32G32_SINT},
{"VK_FORMAT_R32G32_UINT",VK_FORMAT_R32G32_UINT},
{"VK_FORMAT_R32_SFLOAT",VK_FORMAT_R32_SFLOAT},
{"VK_FORMAT_R32_SINT",VK_FORMAT_R32_SINT},
{"VK_FORMAT_R32_UINT",VK_FORMAT_R32_UINT},
{"VK_FORMAT_R4G4B4A4_UNORM_PACK16",VK_FORMAT_R4G4B4A4_UNORM_PACK16},
{"VK_FORMAT_R4G4_UNORM_PACK8",VK_FORMAT_R4G4_UNORM_PACK8},
{"VK_FORMAT_R5G5B5A1_UNORM_PACK16",VK_FORMAT_R5G5B5A1_UNORM_PACK16},
{"VK_FORMAT_R5G6B5_UNORM_PACK16",VK_FORMAT_R5G6B5_UNORM_PACK16},
{"VK_FORMAT_R64G64B64A64_SFLOAT",VK_FORMAT_R64G64B64A64_SFLOAT},
{"VK_FORMAT_R64G64B64A64_SINT",VK_FORMAT_R64G64B64A64_SINT},
{"VK_FORMAT_R64G64B64A64_UINT",VK_FORMAT_R64G64B64A64_UINT},
{"VK_FORMAT_R64G64B64_SFLOAT",VK_FORMAT_R64G64B64_SFLOAT},
{"VK_FORMAT_R64G64B64_SINT",VK_FORMAT_R64G64B64_SINT},
{"VK_FORMAT_R64G64B64_UINT",VK_FORMAT_R64G64B64_UINT},
{"VK_FORMAT_R64G64_SFLOAT",VK_FORMAT_R64G64_SFLOAT},
{"VK_FORMAT_R64G64_SINT",VK_FORMAT_R64G64_SINT},
{"VK_FORMAT_R64G64_UINT",VK_FORMAT_R64G64_UINT},
{"VK_FORMAT_R64_SFLOAT",VK_FORMAT_R64_SFLOAT},
{"VK_FORMAT_R64_SINT",VK_FORMAT_R64_SINT},
{"VK_FORMAT_R64_UINT",VK_FORMAT_R64_UINT},
{"VK_FORMAT_R8G8B8A8_SINT",VK_FORMAT_R8G8B8A8_SINT},
{"VK_FORMAT_R8G8B8A8_SNORM",VK_FORMAT_R8G8B8A8_SNORM},
{"VK_FORMAT_R8G8B8A8_SRGB",VK_FORMAT_R8G8B8A8_SRGB},
{"VK_FORMAT_R8G8B8A8_SSCALED",VK_FORMAT_R8G8B8A8_SSCALED},
{"VK_FORMAT_R8G8B8A8_UINT",VK_FORMAT_R8G8B8A8_UINT},
{"VK_FORMAT_R8G8B8A8_UNORM",VK_FORMAT_R8G8B8A8_UNORM},
{"VK_FORMAT_R8G8B8A8_USCALED",VK_FORMAT_R8G8B8A8_USCALED},
{"VK_FORMAT_R8G8B8_SINT",VK_FORMAT_R8G8B8_SINT},
{"VK_FORMAT_R8G8B8_SNORM",VK_FORMAT_R8G8B8_SNORM},
{"VK_FORMAT_R8G8B8_SRGB",VK_FORMAT_R8G8B8_SRGB},
{"VK_FORMAT_R8G8B8_SSCALED",VK_FORMAT_R8G8B8_SSCALED},
{"VK_FORMAT_R8G8B8_UINT",VK_FORMAT_R8G8B8_UINT},
{"VK_FORMAT_R8G8B8_UNORM",VK_FORMAT_R8G8B8_UNORM},
{"VK_FORMAT_R8G8B8_USCALED",VK_FORMAT_R8G8B8_USCALED},
{"VK_FORMAT_R8G8_SINT",VK_FORMAT_R8G8_SINT},
{"VK_FORMAT_R8G8_SNORM",VK_FORMAT_R8G8_SNORM},
{"VK_FORMAT_R8G8_SRGB",VK_FORMAT_R8G8_SRGB},
{"VK_FORMAT_R8G8_SSCALED",VK_FORMAT_R8G8_SSCALED},
{"VK_FORMAT_R8G8_UINT",VK_FORMAT_R8G8_UINT},
{"VK_FORMAT_R8G8_UNORM",VK_FORMAT_R8G8_UNORM},
{"VK_FORMAT_R8G8_USCALED",VK_FORMAT_R8G8_USCALED},
{"VK_FORMAT_R8_SINT",VK_FORMAT_R8_SINT},
{"VK_FORMAT_R8_SNORM",VK_FORMAT_R8_SNORM},
{"VK_FORMAT_R8_SRGB",VK_FORMAT_R8_SRGB},
{"VK_FORMAT_R8_SSCALED",VK_FORMAT_R8_SSCALED},
{"VK_FORMAT_R8_UINT",VK_FORMAT_R8_UINT},
{"VK_FORMAT_R8_UNORM",VK_FORMAT_R8_UNORM},
{"VK_FORMAT_R8_USCALED",VK_FORMAT_R8_USCALED},
{"VK_FORMAT_S8_UINT",VK_FORMAT_S8_UINT},
{"VK_FORMAT_X8_D24_UNORM_PACK32",VK_FORMAT_X8_D24_UNORM_PACK32},
};
