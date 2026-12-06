"""Generate complete Vulkan field/format dumps from pinned public Vulkan headers.
No game inputs. Renderer feature coverage is checked against the chosen SDK source.
"""
from pathlib import Path
import re,json,sys
R=Path(__file__).resolve().parents[2];sys.path.insert(0,str(R/'tools'))
import env
inc=env.load()['vulkan_headers']/'include/vulkan'
header='\n'.join((inc/n).read_text(encoding='utf-8') for n in ['vulkan_core.h','vulkan_beta.h'])
types=['VkPhysicalDeviceLimits','VkPhysicalDeviceSparseProperties','VkPhysicalDeviceFeatures','VkPhysicalDeviceVulkan11Features','VkPhysicalDeviceVulkan12Features','VkPhysicalDeviceVulkan13Features','VkPhysicalDeviceIDProperties','VkPhysicalDeviceDriverProperties','VkPhysicalDeviceFloatControlsProperties','VkPhysicalDeviceCustomBorderColorPropertiesEXT','VkPhysicalDeviceFragmentShaderInterlockFeaturesEXT','VkPhysicalDeviceNonSeamlessCubeMapFeaturesEXT','VkPhysicalDeviceCustomBorderColorFeaturesEXT','VkPhysicalDeviceRobustness2FeaturesEXT','VkPhysicalDevicePortabilitySubsetFeaturesKHR','VkPhysicalDeviceDynamicRenderingFeaturesKHR','VkPhysicalDeviceShaderDemoteToHelperInvocationFeaturesEXT']
out=['// Generated from pinned Vulkan-Headers v1.4.313; see LICENSES/Vulkan-Headers.txt.\n'];fields=set();count=0
for typ in types:
 canonical=typ
 while True:
  m=re.search(r'typedef struct '+canonical+r' \{(.*?)\} '+canonical+r';',header,re.S)
  if m:break
  alias=re.search(r'typedef (\w+) '+canonical+r';',header);assert alias,canonical
  canonical=alias[1]
 out.append(f'static void dump(std::ostream& o, const {typ}& v) {{\n o << "[{typ}]\\n";\n')
 for line in m[1].splitlines():
  f=re.match(r'\s*(\w+)\s+(\w+)(\[[^;]+\])?;',line)
  if not f:continue
  ctype,name,arr=f.groups()
  if name in ['sType','pNext']:continue
  fields.add(name);count+=1
  out.append(f' o << "{name}="; ')
  if arr and ctype=='char':out.append(f'o << v.{name};')
  elif arr:out.append(f'for(auto x:v.{name}) o << +x << ",";')
  elif ctype=='VkConformanceVersion':out.append(f'o << +v.{name}.major << "." << +v.{name}.minor << "." << +v.{name}.subminor << "." << +v.{name}.patch;')
  else:out.append(f'o << v.{name};')
  out.append(' o << "\\n";\n')
 out.append('}\n')
sdk=R/'sdk/upstream/src/gpu/xenos';dev=(sdk/'host/vulkan/vulkan_device.cpp').read_text()
used=set(re.findall(r'\bREX_VK_FEATURE\((\w+)\)',dev));used.update(re.findall(r'\bREX_VK_FEATURE_2\(\w+,\s*(\w+)\)',dev));used.discard('name')
assert not used-fields,used-fields
exts=set('VK_'+x for x in re.findall(r'\bREX_VK_(?:STRUCT|LOCAL)_(?:PROMOTED_)?EXTENSION\(([A-Z0-9_]+[a-z][A-Za-z0-9_]+)',dev))
for p in (sdk/'host/vulkan').glob('*.cpp'):exts.update(re.findall(r'"(VK_[A-Z]+_[a-zA-Z0-9_]+)"',p.read_text()))
format_enum=re.search(r'typedef enum VkFormat \{(.*?)\} VkFormat;',header,re.S)[1]
valid_ext=set(re.findall(r'#define \w+_EXTENSION_NAME\s+"(VK_[^"]+)"',header))
exts &= valid_ext
known=set(re.findall(r'^\s*(VK_FORMAT_[A-Za-z0-9_]+)\s*=',format_enum,re.M));formats=set()
for p in sdk.rglob('*.cpp'):formats.update(re.findall(r'\bVK_FORMAT_[A-Za-z0-9_]+\b',p.read_text(encoding='utf-8')))
formats|={x for x in known if re.match(r'VK_FORMAT_(BC|ASTC|ETC|EAC)',x)};formats |= known;formats&=known;formats.discard('VK_FORMAT_UNDEFINED');formats.discard('VK_FORMAT_MAX_ENUM')
assert 'VK_FORMAT_BC1_RGBA_UNORM_BLOCK' in formats
assert 'VK_FORMAT_ASTC_4x4_UNORM_BLOCK' in formats
assert 'VK_FORMAT_ETC2_R8G8B8_UNORM_BLOCK' in formats
assert 'VK_FORMAT_D24_UNORM_S8_UINT' in formats
out.append('static const char* rendererExtensions[]={'+','.join('"'+x+'"' for x in sorted(exts))+'};\n')
out.append('struct NamedFormat { const char* name; VkFormat value; };\nstatic const NamedFormat probeFormats[]={\n'+''.join('{"'+x+'",'+x+'},\n' for x in sorted(formats))+'};\n')
(R/'tools/thor-probe/native/generated_fields.inc').write_text(''.join(out),encoding='utf-8',newline='\n')
(R/'docs/evidence/probe-coverage.json').write_text(json.dumps({'sdk_pin':'ebac1cf0d04bab0042a5dd6148b34ab3953e9c0d','vulkan_headers_pin':'409c16be502e39fe70dd6fe2d9ad4842ef2c9a53','structs':types,'fields_dumped':count,'renderer_features_covered':sorted(used),'renderer_extensions':sorted(exts),'format_count':len(formats),'formats':sorted(formats),'hardware_tested':False},indent=2)+'\n')
print('Probe coverage:',count,'fields,',len(used),'renderer feature fields,',len(formats),'formats')
