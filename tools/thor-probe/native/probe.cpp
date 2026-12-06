// SPDX-License-Identifier: GPL-3.0-only
#include <jni.h>
#include <vulkan/vulkan.h>
#include <unistd.h>
#include <algorithm>
#include <fstream>
#include <sstream>
#include <string>
#include <vector>
#include <set>
#include <iomanip>
#include "generated_fields.inc"
static std::string read(const std::string& p){std::ifstream f(p);if(!f)return "unavailable";std::stringstream s;s<<f.rdbuf();return s.str();}
static void uuid(std::ostream& o,const uint8_t* p,size_t n){for(size_t i=0;i<n;i++)o<<std::hex<<std::setw(2)<<std::setfill('0')<<unsigned(p[i]);o<<std::dec<<'\n';}
template<class T> static void queryFeature(std::ostream& o,VkPhysicalDevice d,VkStructureType type,bool supported){
 if(!supported){o<<"featureStructure "<<type<<"=not supported by core version/extension\n";return;}
 T v{};v.sType=type;VkPhysicalDeviceFeatures2 f{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2};f.pNext=&v;vkGetPhysicalDeviceFeatures2(d,&f);dump(o,v);
}
template<class T> static void queryProperty(std::ostream& o,VkPhysicalDevice d,VkStructureType type,bool supported){
 if(!supported){o<<"propertyStructure "<<type<<"=not supported by core version/extension\n";return;}
 T v{};v.sType=type;VkPhysicalDeviceProperties2 p{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2};p.pNext=&v;vkGetPhysicalDeviceProperties2(d,&p);dump(o,v);
}
static std::string collect(){
 std::ostringstream o;o<<"hostPageSize="<<sysconf(_SC_PAGESIZE)<<"\ncpuConfigured="<<sysconf(_SC_NPROCESSORS_CONF)<<" cpuOnline="<<sysconf(_SC_NPROCESSORS_ONLN)<<'\n';
 o<<"cpuPresent="<<read("/sys/devices/system/cpu/present")<<"cpuOnlineMask="<<read("/sys/devices/system/cpu/online");
 for(long i=0;i<std::min(256L,sysconf(_SC_NPROCESSORS_CONF));i++){
  std::string p="/sys/devices/system/cpu/cpu"+std::to_string(i)+"/";o<<"[cpu"<<i<<"]\n";
  for(const char* name:{"topology/core_id","topology/physical_package_id","topology/cluster_id","topology/thread_siblings_list","cpu_capacity","cpufreq/cpuinfo_max_freq","cpufreq/scaling_cur_freq"})o<<name<<"="<<read(p+name)<<'\n';
 }
 o<<"[meminfo]\n"<<read("/proc/meminfo");
 uint32_t ver=VK_API_VERSION_1_0;auto enumVer=reinterpret_cast<PFN_vkEnumerateInstanceVersion>(vkGetInstanceProcAddr(nullptr,"vkEnumerateInstanceVersion"));if(enumVer)enumVer(&ver);
 o<<"instanceApiVersion="<<VK_API_VERSION_MAJOR(ver)<<'.'<<VK_API_VERSION_MINOR(ver)<<'.'<<VK_API_VERSION_PATCH(ver)<<'\n';
 uint32_t n=0;VkResult result=vkEnumerateInstanceExtensionProperties(nullptr,&n,nullptr);o<<"instanceExtensionQueryResult="<<result<<'\n';
 std::vector<VkExtensionProperties> ie(n);if(n)vkEnumerateInstanceExtensionProperties(nullptr,&n,ie.data());std::set<std::string> instanceExt;
 for(auto& e:ie){o<<"instanceExtension="<<e.extensionName<<" spec="<<e.specVersion<<'\n';instanceExt.insert(e.extensionName);}
 n=0;vkEnumerateInstanceLayerProperties(&n,nullptr);std::vector<VkLayerProperties> layers(n);if(n)vkEnumerateInstanceLayerProperties(&n,layers.data());
 for(auto& l:layers)o<<"instanceLayer="<<l.layerName<<" spec="<<l.specVersion<<" impl="<<l.implementationVersion<<" description="<<l.description<<'\n';
 VkApplicationInfo ai{VK_STRUCTURE_TYPE_APPLICATION_INFO};ai.pApplicationName="EmergenceNativeProbe";ai.apiVersion=std::min(ver,VK_API_VERSION_1_3);
 VkInstanceCreateInfo ci{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};ci.pApplicationInfo=&ai;VkInstance inst{};
 result=vkCreateInstance(&ci,nullptr,&inst);o<<"vkCreateInstance="<<result<<'\n';if(result!=VK_SUCCESS)return o.str();
 n=0;result=vkEnumeratePhysicalDevices(inst,&n,nullptr);o<<"physicalDevicesResult="<<result<<" count="<<n<<'\n';std::vector<VkPhysicalDevice> devices(n);if(n)vkEnumeratePhysicalDevices(inst,&n,devices.data());
 for(auto d:devices){
  VkPhysicalDeviceProperties p{};vkGetPhysicalDeviceProperties(d,&p);o<<"[device]\nname="<<p.deviceName<<" apiVersion="<<p.apiVersion<<" driverVersion="<<p.driverVersion<<" vendorID="<<p.vendorID<<" deviceID="<<p.deviceID<<" deviceType="<<p.deviceType<<"\npipelineCacheUUID=";uuid(o,p.pipelineCacheUUID,VK_UUID_SIZE);dump(o,p.limits);dump(o,p.sparseProperties);
  uint32_t ec=0;vkEnumerateDeviceExtensionProperties(d,nullptr,&ec,nullptr);std::vector<VkExtensionProperties> ex(ec);if(ec)vkEnumerateDeviceExtensionProperties(d,nullptr,&ec,ex.data());std::set<std::string> names;
  for(auto& e:ex){names.insert(e.extensionName);o<<"deviceExtension="<<e.extensionName<<" spec="<<e.specVersion<<'\n';}
  for(auto e:rendererExtensions)o<<"rendererExtension "<<e<<" advertised="<<(names.count(e)||instanceExt.count(e))<<" (core promotion must also be considered)\n";
  VkPhysicalDeviceFeatures f{};vkGetPhysicalDeviceFeatures(d,&f);dump(o,f);
  bool q2=ver>=VK_API_VERSION_1_1&&p.apiVersion>=VK_API_VERSION_1_1;
  if(q2){
   queryFeature<VkPhysicalDeviceVulkan11Features>(o,d,VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_1_FEATURES,p.apiVersion>=VK_API_VERSION_1_2);
   queryFeature<VkPhysicalDeviceVulkan12Features>(o,d,VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES,p.apiVersion>=VK_API_VERSION_1_2);
   queryFeature<VkPhysicalDeviceVulkan13Features>(o,d,VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES,p.apiVersion>=VK_API_VERSION_1_3);
   queryProperty<VkPhysicalDeviceIDProperties>(o,d,VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_ID_PROPERTIES,true);
   queryProperty<VkPhysicalDeviceDriverProperties>(o,d,VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DRIVER_PROPERTIES,p.apiVersion>=VK_API_VERSION_1_2||names.count("VK_KHR_driver_properties"));
   queryProperty<VkPhysicalDeviceFloatControlsProperties>(o,d,VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FLOAT_CONTROLS_PROPERTIES,p.apiVersion>=VK_API_VERSION_1_2||names.count("VK_KHR_shader_float_controls"));
   queryProperty<VkPhysicalDeviceCustomBorderColorPropertiesEXT>(o,d,VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_CUSTOM_BORDER_COLOR_PROPERTIES_EXT,names.count("VK_EXT_custom_border_color"));
   queryFeature<VkPhysicalDeviceFragmentShaderInterlockFeaturesEXT>(o,d,VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FRAGMENT_SHADER_INTERLOCK_FEATURES_EXT,names.count("VK_EXT_fragment_shader_interlock"));
   queryFeature<VkPhysicalDeviceNonSeamlessCubeMapFeaturesEXT>(o,d,VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_NON_SEAMLESS_CUBE_MAP_FEATURES_EXT,names.count("VK_EXT_non_seamless_cube_map"));
   queryFeature<VkPhysicalDeviceCustomBorderColorFeaturesEXT>(o,d,VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_CUSTOM_BORDER_COLOR_FEATURES_EXT,names.count("VK_EXT_custom_border_color"));
   queryFeature<VkPhysicalDeviceRobustness2FeaturesEXT>(o,d,VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_ROBUSTNESS_2_FEATURES_EXT,names.count("VK_EXT_robustness2"));
   queryFeature<VkPhysicalDevicePortabilitySubsetFeaturesKHR>(o,d,VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PORTABILITY_SUBSET_FEATURES_KHR,names.count("VK_KHR_portability_subset"));
   queryFeature<VkPhysicalDeviceDynamicRenderingFeaturesKHR>(o,d,VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DYNAMIC_RENDERING_FEATURES_KHR,names.count("VK_KHR_dynamic_rendering")||p.apiVersion>=VK_API_VERSION_1_3);
   queryFeature<VkPhysicalDeviceShaderDemoteToHelperInvocationFeaturesEXT>(o,d,VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_DEMOTE_TO_HELPER_INVOCATION_FEATURES_EXT,names.count("VK_EXT_shader_demote_to_helper_invocation")||p.apiVersion>=VK_API_VERSION_1_3);
  }else o<<"properties2/features2 unavailable for this probe's core query path\n";
  VkPhysicalDeviceMemoryProperties memory{};vkGetPhysicalDeviceMemoryProperties(d,&memory);
  for(uint32_t i=0;i<memory.memoryHeapCount;i++)o<<"heap="<<i<<" size="<<memory.memoryHeaps[i].size<<" flags="<<memory.memoryHeaps[i].flags<<'\n';
  for(uint32_t i=0;i<memory.memoryTypeCount;i++)o<<"memoryType="<<i<<" heap="<<memory.memoryTypes[i].heapIndex<<" flags="<<memory.memoryTypes[i].propertyFlags<<'\n';
  uint32_t qc=0;vkGetPhysicalDeviceQueueFamilyProperties(d,&qc,nullptr);std::vector<VkQueueFamilyProperties> queues(qc);vkGetPhysicalDeviceQueueFamilyProperties(d,&qc,queues.data());
  for(uint32_t i=0;i<qc;i++)o<<"queueFamily="<<i<<" flags="<<queues[i].queueFlags<<" count="<<queues[i].queueCount<<" timestampValidBits="<<queues[i].timestampValidBits<<'\n';
  for(auto format:probeFormats){
   VkFormatProperties fp{};vkGetPhysicalDeviceFormatProperties(d,format.value,&fp);o<<"format="<<format.name<<" linear="<<fp.linearTilingFeatures<<" optimal="<<fp.optimalTilingFeatures<<" buffer="<<fp.bufferFeatures;
   o<<" sampled="<<bool(fp.optimalTilingFeatures&VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT)<<" filterLinear="<<bool(fp.optimalTilingFeatures&VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT)<<" storage="<<bool(fp.optimalTilingFeatures&VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT)<<" atomic="<<bool(fp.optimalTilingFeatures&VK_FORMAT_FEATURE_STORAGE_IMAGE_ATOMIC_BIT)<<" colorAttachment="<<bool(fp.optimalTilingFeatures&VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BIT)<<" blend="<<bool(fp.optimalTilingFeatures&VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BLEND_BIT)<<" depthStencil="<<bool(fp.optimalTilingFeatures&VK_FORMAT_FEATURE_DEPTH_STENCIL_ATTACHMENT_BIT);
   VkImageFormatProperties ip{};auto ir=vkGetPhysicalDeviceImageFormatProperties(d,format.value,VK_IMAGE_TYPE_2D,VK_IMAGE_TILING_OPTIMAL,VK_IMAGE_USAGE_SAMPLED_BIT,0,&ip);o<<" sampled2DResult="<<ir;if(ir==VK_SUCCESS)o<<" maxWidth="<<ip.maxExtent.width<<" maxHeight="<<ip.maxExtent.height<<" samples="<<ip.sampleCounts;o<<'\n';
  }
 }
 vkDestroyInstance(inst,nullptr);o<<"probeComplete=true\nNo rendering, surface presentation, custom driver or game performance has been tested.\n";return o.str();
}
extern "C" JNIEXPORT jstring JNICALL Java_org_emergencenative_thorprobe_MainActivity_collectNative(JNIEnv* e,jobject){try{auto s=collect();return e->NewStringUTF(s.c_str());}catch(const std::exception& x){return e->NewStringUTF(x.what());}}
