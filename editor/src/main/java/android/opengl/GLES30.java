package android.opengl;

import java.nio.*;
import org.lwjgl.opengl.*;
import org.lwjgl.system.MemoryUtil;

/** Desktop stand-in for Android's GLES30: the same static calls, forwarded to LWJGL (desktop OpenGL 4.3 core). */
@SuppressWarnings("unused")
public class GLES30 {
    public static final int GL_ACTIVE_ATTRIBUTES = 35721;
    public static final int GL_ACTIVE_ATTRIBUTE_MAX_LENGTH = 35722;
    public static final int GL_ACTIVE_TEXTURE = 34016;
    public static final int GL_ACTIVE_UNIFORMS = 35718;
    public static final int GL_ACTIVE_UNIFORM_BLOCKS = 35382;
    public static final int GL_ACTIVE_UNIFORM_BLOCK_MAX_NAME_LENGTH = 35381;
    public static final int GL_ACTIVE_UNIFORM_MAX_LENGTH = 35719;
    public static final int GL_ALIASED_LINE_WIDTH_RANGE = 33902;
    public static final int GL_ALIASED_POINT_SIZE_RANGE = 33901;
    public static final int GL_ALPHA = 6406;
    public static final int GL_ALPHA_BITS = 3413;
    public static final int GL_ALREADY_SIGNALED = 37146;
    public static final int GL_ALWAYS = 519;
    public static final int GL_ANY_SAMPLES_PASSED = 35887;
    public static final int GL_ANY_SAMPLES_PASSED_CONSERVATIVE = 36202;
    public static final int GL_ARRAY_BUFFER = 34962;
    public static final int GL_ARRAY_BUFFER_BINDING = 34964;
    public static final int GL_ATTACHED_SHADERS = 35717;
    public static final int GL_BACK = 1029;
    public static final int GL_BLEND = 3042;
    public static final int GL_BLEND_COLOR = 32773;
    public static final int GL_BLEND_DST_ALPHA = 32970;
    public static final int GL_BLEND_DST_RGB = 32968;
    public static final int GL_BLEND_EQUATION = 32777;
    public static final int GL_BLEND_EQUATION_ALPHA = 34877;
    public static final int GL_BLEND_EQUATION_RGB = 32777;
    public static final int GL_BLEND_SRC_ALPHA = 32971;
    public static final int GL_BLEND_SRC_RGB = 32969;
    public static final int GL_BLUE = 6405;
    public static final int GL_BLUE_BITS = 3412;
    public static final int GL_BOOL = 35670;
    public static final int GL_BOOL_VEC2 = 35671;
    public static final int GL_BOOL_VEC3 = 35672;
    public static final int GL_BOOL_VEC4 = 35673;
    public static final int GL_BUFFER_ACCESS_FLAGS = 37151;
    public static final int GL_BUFFER_MAPPED = 35004;
    public static final int GL_BUFFER_MAP_LENGTH = 37152;
    public static final int GL_BUFFER_MAP_OFFSET = 37153;
    public static final int GL_BUFFER_MAP_POINTER = 35005;
    public static final int GL_BUFFER_SIZE = 34660;
    public static final int GL_BUFFER_USAGE = 34661;
    public static final int GL_BYTE = 5120;
    public static final int GL_CCW = 2305;
    public static final int GL_CLAMP_TO_EDGE = 33071;
    public static final int GL_COLOR = 6144;
    public static final int GL_COLOR_ATTACHMENT0 = 36064;
    public static final int GL_COLOR_ATTACHMENT1 = 36065;
    public static final int GL_COLOR_ATTACHMENT10 = 36074;
    public static final int GL_COLOR_ATTACHMENT11 = 36075;
    public static final int GL_COLOR_ATTACHMENT12 = 36076;
    public static final int GL_COLOR_ATTACHMENT13 = 36077;
    public static final int GL_COLOR_ATTACHMENT14 = 36078;
    public static final int GL_COLOR_ATTACHMENT15 = 36079;
    public static final int GL_COLOR_ATTACHMENT2 = 36066;
    public static final int GL_COLOR_ATTACHMENT3 = 36067;
    public static final int GL_COLOR_ATTACHMENT4 = 36068;
    public static final int GL_COLOR_ATTACHMENT5 = 36069;
    public static final int GL_COLOR_ATTACHMENT6 = 36070;
    public static final int GL_COLOR_ATTACHMENT7 = 36071;
    public static final int GL_COLOR_ATTACHMENT8 = 36072;
    public static final int GL_COLOR_ATTACHMENT9 = 36073;
    public static final int GL_COLOR_BUFFER_BIT = 16384;
    public static final int GL_COLOR_CLEAR_VALUE = 3106;
    public static final int GL_COLOR_WRITEMASK = 3107;
    public static final int GL_COMPARE_REF_TO_TEXTURE = 34894;
    public static final int GL_COMPILE_STATUS = 35713;
    public static final int GL_COMPRESSED_R11_EAC = 37488;
    public static final int GL_COMPRESSED_RG11_EAC = 37490;
    public static final int GL_COMPRESSED_RGB8_ETC2 = 37492;
    public static final int GL_COMPRESSED_RGB8_PUNCHTHROUGH_ALPHA1_ETC2 = 37494;
    public static final int GL_COMPRESSED_RGBA8_ETC2_EAC = 37496;
    public static final int GL_COMPRESSED_SIGNED_R11_EAC = 37489;
    public static final int GL_COMPRESSED_SIGNED_RG11_EAC = 37491;
    public static final int GL_COMPRESSED_SRGB8_ALPHA8_ETC2_EAC = 37497;
    public static final int GL_COMPRESSED_SRGB8_ETC2 = 37493;
    public static final int GL_COMPRESSED_SRGB8_PUNCHTHROUGH_ALPHA1_ETC2 = 37495;
    public static final int GL_COMPRESSED_TEXTURE_FORMATS = 34467;
    public static final int GL_CONDITION_SATISFIED = 37148;
    public static final int GL_CONSTANT_ALPHA = 32771;
    public static final int GL_CONSTANT_COLOR = 32769;
    public static final int GL_COPY_READ_BUFFER = 36662;
    public static final int GL_COPY_READ_BUFFER_BINDING = 36662;
    public static final int GL_COPY_WRITE_BUFFER = 36663;
    public static final int GL_COPY_WRITE_BUFFER_BINDING = 36663;
    public static final int GL_CULL_FACE = 2884;
    public static final int GL_CULL_FACE_MODE = 2885;
    public static final int GL_CURRENT_PROGRAM = 35725;
    public static final int GL_CURRENT_QUERY = 34917;
    public static final int GL_CURRENT_VERTEX_ATTRIB = 34342;
    public static final int GL_CW = 2304;
    public static final int GL_DECR = 7683;
    public static final int GL_DECR_WRAP = 34056;
    public static final int GL_DELETE_STATUS = 35712;
    public static final int GL_DEPTH = 6145;
    public static final int GL_DEPTH24_STENCIL8 = 35056;
    public static final int GL_DEPTH32F_STENCIL8 = 36013;
    public static final int GL_DEPTH_ATTACHMENT = 36096;
    public static final int GL_DEPTH_BITS = 3414;
    public static final int GL_DEPTH_BUFFER_BIT = 256;
    public static final int GL_DEPTH_CLEAR_VALUE = 2931;
    public static final int GL_DEPTH_COMPONENT = 6402;
    public static final int GL_DEPTH_COMPONENT16 = 33189;
    public static final int GL_DEPTH_COMPONENT24 = 33190;
    public static final int GL_DEPTH_COMPONENT32F = 36012;
    public static final int GL_DEPTH_FUNC = 2932;
    public static final int GL_DEPTH_RANGE = 2928;
    public static final int GL_DEPTH_STENCIL = 34041;
    public static final int GL_DEPTH_STENCIL_ATTACHMENT = 33306;
    public static final int GL_DEPTH_TEST = 2929;
    public static final int GL_DEPTH_WRITEMASK = 2930;
    public static final int GL_DITHER = 3024;
    public static final int GL_DONT_CARE = 4352;
    public static final int GL_DRAW_BUFFER0 = 34853;
    public static final int GL_DRAW_BUFFER1 = 34854;
    public static final int GL_DRAW_BUFFER10 = 34863;
    public static final int GL_DRAW_BUFFER11 = 34864;
    public static final int GL_DRAW_BUFFER12 = 34865;
    public static final int GL_DRAW_BUFFER13 = 34866;
    public static final int GL_DRAW_BUFFER14 = 34867;
    public static final int GL_DRAW_BUFFER15 = 34868;
    public static final int GL_DRAW_BUFFER2 = 34855;
    public static final int GL_DRAW_BUFFER3 = 34856;
    public static final int GL_DRAW_BUFFER4 = 34857;
    public static final int GL_DRAW_BUFFER5 = 34858;
    public static final int GL_DRAW_BUFFER6 = 34859;
    public static final int GL_DRAW_BUFFER7 = 34860;
    public static final int GL_DRAW_BUFFER8 = 34861;
    public static final int GL_DRAW_BUFFER9 = 34862;
    public static final int GL_DRAW_FRAMEBUFFER = 36009;
    public static final int GL_DRAW_FRAMEBUFFER_BINDING = 36006;
    public static final int GL_DST_ALPHA = 772;
    public static final int GL_DST_COLOR = 774;
    public static final int GL_DYNAMIC_COPY = 35050;
    public static final int GL_DYNAMIC_DRAW = 35048;
    public static final int GL_DYNAMIC_READ = 35049;
    public static final int GL_ELEMENT_ARRAY_BUFFER = 34963;
    public static final int GL_ELEMENT_ARRAY_BUFFER_BINDING = 34965;
    public static final int GL_EQUAL = 514;
    public static final int GL_EXTENSIONS = 7939;
    public static final int GL_FALSE = 0;
    public static final int GL_FASTEST = 4353;
    public static final int GL_FIXED = 5132;
    public static final int GL_FLOAT = 5126;
    public static final int GL_FLOAT_32_UNSIGNED_INT_24_8_REV = 36269;
    public static final int GL_FLOAT_MAT2 = 35674;
    public static final int GL_FLOAT_MAT2x3 = 35685;
    public static final int GL_FLOAT_MAT2x4 = 35686;
    public static final int GL_FLOAT_MAT3 = 35675;
    public static final int GL_FLOAT_MAT3x2 = 35687;
    public static final int GL_FLOAT_MAT3x4 = 35688;
    public static final int GL_FLOAT_MAT4 = 35676;
    public static final int GL_FLOAT_MAT4x2 = 35689;
    public static final int GL_FLOAT_MAT4x3 = 35690;
    public static final int GL_FLOAT_VEC2 = 35664;
    public static final int GL_FLOAT_VEC3 = 35665;
    public static final int GL_FLOAT_VEC4 = 35666;
    public static final int GL_FRAGMENT_SHADER = 35632;
    public static final int GL_FRAGMENT_SHADER_DERIVATIVE_HINT = 35723;
    public static final int GL_FRAMEBUFFER = 36160;
    public static final int GL_FRAMEBUFFER_ATTACHMENT_ALPHA_SIZE = 33301;
    public static final int GL_FRAMEBUFFER_ATTACHMENT_BLUE_SIZE = 33300;
    public static final int GL_FRAMEBUFFER_ATTACHMENT_COLOR_ENCODING = 33296;
    public static final int GL_FRAMEBUFFER_ATTACHMENT_COMPONENT_TYPE = 33297;
    public static final int GL_FRAMEBUFFER_ATTACHMENT_DEPTH_SIZE = 33302;
    public static final int GL_FRAMEBUFFER_ATTACHMENT_GREEN_SIZE = 33299;
    public static final int GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME = 36049;
    public static final int GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE = 36048;
    public static final int GL_FRAMEBUFFER_ATTACHMENT_RED_SIZE = 33298;
    public static final int GL_FRAMEBUFFER_ATTACHMENT_STENCIL_SIZE = 33303;
    public static final int GL_FRAMEBUFFER_ATTACHMENT_TEXTURE_CUBE_MAP_FACE = 36051;
    public static final int GL_FRAMEBUFFER_ATTACHMENT_TEXTURE_LAYER = 36052;
    public static final int GL_FRAMEBUFFER_ATTACHMENT_TEXTURE_LEVEL = 36050;
    public static final int GL_FRAMEBUFFER_BINDING = 36006;
    public static final int GL_FRAMEBUFFER_COMPLETE = 36053;
    public static final int GL_FRAMEBUFFER_DEFAULT = 33304;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT = 36054;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_DIMENSIONS = 36057;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT = 36055;
    public static final int GL_FRAMEBUFFER_INCOMPLETE_MULTISAMPLE = 36182;
    public static final int GL_FRAMEBUFFER_UNDEFINED = 33305;
    public static final int GL_FRAMEBUFFER_UNSUPPORTED = 36061;
    public static final int GL_FRONT = 1028;
    public static final int GL_FRONT_AND_BACK = 1032;
    public static final int GL_FRONT_FACE = 2886;
    public static final int GL_FUNC_ADD = 32774;
    public static final int GL_FUNC_REVERSE_SUBTRACT = 32779;
    public static final int GL_FUNC_SUBTRACT = 32778;
    public static final int GL_GENERATE_MIPMAP_HINT = 33170;
    public static final int GL_GEQUAL = 518;
    public static final int GL_GREATER = 516;
    public static final int GL_GREEN = 6404;
    public static final int GL_GREEN_BITS = 3411;
    public static final int GL_HALF_FLOAT = 5131;
    public static final int GL_HIGH_FLOAT = 36338;
    public static final int GL_HIGH_INT = 36341;
    public static final int GL_IMPLEMENTATION_COLOR_READ_FORMAT = 35739;
    public static final int GL_IMPLEMENTATION_COLOR_READ_TYPE = 35738;
    public static final int GL_INCR = 7682;
    public static final int GL_INCR_WRAP = 34055;
    public static final int GL_INFO_LOG_LENGTH = 35716;
    public static final int GL_INT = 5124;
    public static final int GL_INTERLEAVED_ATTRIBS = 35980;
    public static final int GL_INT_2_10_10_10_REV = 36255;
    public static final int GL_INT_SAMPLER_2D = 36298;
    public static final int GL_INT_SAMPLER_2D_ARRAY = 36303;
    public static final int GL_INT_SAMPLER_3D = 36299;
    public static final int GL_INT_SAMPLER_CUBE = 36300;
    public static final int GL_INT_VEC2 = 35667;
    public static final int GL_INT_VEC3 = 35668;
    public static final int GL_INT_VEC4 = 35669;
    public static final int GL_INVALID_ENUM = 1280;
    public static final int GL_INVALID_FRAMEBUFFER_OPERATION = 1286;
    public static final int GL_INVALID_INDEX = -1;
    public static final int GL_INVALID_OPERATION = 1282;
    public static final int GL_INVALID_VALUE = 1281;
    public static final int GL_INVERT = 5386;
    public static final int GL_KEEP = 7680;
    public static final int GL_LEQUAL = 515;
    public static final int GL_LESS = 513;
    public static final int GL_LINEAR = 9729;
    public static final int GL_LINEAR_MIPMAP_LINEAR = 9987;
    public static final int GL_LINEAR_MIPMAP_NEAREST = 9985;
    public static final int GL_LINES = 1;
    public static final int GL_LINE_LOOP = 2;
    public static final int GL_LINE_STRIP = 3;
    public static final int GL_LINE_WIDTH = 2849;
    public static final int GL_LINK_STATUS = 35714;
    public static final int GL_LOW_FLOAT = 36336;
    public static final int GL_LOW_INT = 36339;
    public static final int GL_LUMINANCE = 6409;
    public static final int GL_LUMINANCE_ALPHA = 6410;
    public static final int GL_MAJOR_VERSION = 33307;
    public static final int GL_MAP_FLUSH_EXPLICIT_BIT = 16;
    public static final int GL_MAP_INVALIDATE_BUFFER_BIT = 8;
    public static final int GL_MAP_INVALIDATE_RANGE_BIT = 4;
    public static final int GL_MAP_READ_BIT = 1;
    public static final int GL_MAP_UNSYNCHRONIZED_BIT = 32;
    public static final int GL_MAP_WRITE_BIT = 2;
    public static final int GL_MAX = 32776;
    public static final int GL_MAX_3D_TEXTURE_SIZE = 32883;
    public static final int GL_MAX_ARRAY_TEXTURE_LAYERS = 35071;
    public static final int GL_MAX_COLOR_ATTACHMENTS = 36063;
    public static final int GL_MAX_COMBINED_FRAGMENT_UNIFORM_COMPONENTS = 35379;
    public static final int GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS = 35661;
    public static final int GL_MAX_COMBINED_UNIFORM_BLOCKS = 35374;
    public static final int GL_MAX_COMBINED_VERTEX_UNIFORM_COMPONENTS = 35377;
    public static final int GL_MAX_CUBE_MAP_TEXTURE_SIZE = 34076;
    public static final int GL_MAX_DRAW_BUFFERS = 34852;
    public static final int GL_MAX_ELEMENTS_INDICES = 33001;
    public static final int GL_MAX_ELEMENTS_VERTICES = 33000;
    public static final int GL_MAX_ELEMENT_INDEX = 36203;
    public static final int GL_MAX_FRAGMENT_INPUT_COMPONENTS = 37157;
    public static final int GL_MAX_FRAGMENT_UNIFORM_BLOCKS = 35373;
    public static final int GL_MAX_FRAGMENT_UNIFORM_COMPONENTS = 35657;
    public static final int GL_MAX_FRAGMENT_UNIFORM_VECTORS = 36349;
    public static final int GL_MAX_PROGRAM_TEXEL_OFFSET = 35077;
    public static final int GL_MAX_RENDERBUFFER_SIZE = 34024;
    public static final int GL_MAX_SAMPLES = 36183;
    public static final int GL_MAX_SERVER_WAIT_TIMEOUT = 37137;
    public static final int GL_MAX_TEXTURE_IMAGE_UNITS = 34930;
    public static final int GL_MAX_TEXTURE_LOD_BIAS = 34045;
    public static final int GL_MAX_TEXTURE_SIZE = 3379;
    public static final int GL_MAX_TRANSFORM_FEEDBACK_INTERLEAVED_COMPONENTS = 35978;
    public static final int GL_MAX_TRANSFORM_FEEDBACK_SEPARATE_ATTRIBS = 35979;
    public static final int GL_MAX_TRANSFORM_FEEDBACK_SEPARATE_COMPONENTS = 35968;
    public static final int GL_MAX_UNIFORM_BLOCK_SIZE = 35376;
    public static final int GL_MAX_UNIFORM_BUFFER_BINDINGS = 35375;
    public static final int GL_MAX_VARYING_COMPONENTS = 35659;
    public static final int GL_MAX_VARYING_VECTORS = 36348;
    public static final int GL_MAX_VERTEX_ATTRIBS = 34921;
    public static final int GL_MAX_VERTEX_OUTPUT_COMPONENTS = 37154;
    public static final int GL_MAX_VERTEX_TEXTURE_IMAGE_UNITS = 35660;
    public static final int GL_MAX_VERTEX_UNIFORM_BLOCKS = 35371;
    public static final int GL_MAX_VERTEX_UNIFORM_COMPONENTS = 35658;
    public static final int GL_MAX_VERTEX_UNIFORM_VECTORS = 36347;
    public static final int GL_MAX_VIEWPORT_DIMS = 3386;
    public static final int GL_MEDIUM_FLOAT = 36337;
    public static final int GL_MEDIUM_INT = 36340;
    public static final int GL_MIN = 32775;
    public static final int GL_MINOR_VERSION = 33308;
    public static final int GL_MIN_PROGRAM_TEXEL_OFFSET = 35076;
    public static final int GL_MIRRORED_REPEAT = 33648;
    public static final int GL_NEAREST = 9728;
    public static final int GL_NEAREST_MIPMAP_LINEAR = 9986;
    public static final int GL_NEAREST_MIPMAP_NEAREST = 9984;
    public static final int GL_NEVER = 512;
    public static final int GL_NICEST = 4354;
    public static final int GL_NONE = 0;
    public static final int GL_NOTEQUAL = 517;
    public static final int GL_NO_ERROR = 0;
    public static final int GL_NUM_COMPRESSED_TEXTURE_FORMATS = 34466;
    public static final int GL_NUM_EXTENSIONS = 33309;
    public static final int GL_NUM_PROGRAM_BINARY_FORMATS = 34814;
    public static final int GL_NUM_SAMPLE_COUNTS = 37760;
    public static final int GL_NUM_SHADER_BINARY_FORMATS = 36345;
    public static final int GL_OBJECT_TYPE = 37138;
    public static final int GL_ONE = 1;
    public static final int GL_ONE_MINUS_CONSTANT_ALPHA = 32772;
    public static final int GL_ONE_MINUS_CONSTANT_COLOR = 32770;
    public static final int GL_ONE_MINUS_DST_ALPHA = 773;
    public static final int GL_ONE_MINUS_DST_COLOR = 775;
    public static final int GL_ONE_MINUS_SRC_ALPHA = 771;
    public static final int GL_ONE_MINUS_SRC_COLOR = 769;
    public static final int GL_OUT_OF_MEMORY = 1285;
    public static final int GL_PACK_ALIGNMENT = 3333;
    public static final int GL_PACK_ROW_LENGTH = 3330;
    public static final int GL_PACK_SKIP_PIXELS = 3332;
    public static final int GL_PACK_SKIP_ROWS = 3331;
    public static final int GL_PIXEL_PACK_BUFFER = 35051;
    public static final int GL_PIXEL_PACK_BUFFER_BINDING = 35053;
    public static final int GL_PIXEL_UNPACK_BUFFER = 35052;
    public static final int GL_PIXEL_UNPACK_BUFFER_BINDING = 35055;
    public static final int GL_POINTS = 0;
    public static final int GL_POLYGON_OFFSET_FACTOR = 32824;
    public static final int GL_POLYGON_OFFSET_FILL = 32823;
    public static final int GL_POLYGON_OFFSET_UNITS = 10752;
    public static final int GL_PRIMITIVE_RESTART_FIXED_INDEX = 36201;
    public static final int GL_PROGRAM_BINARY_FORMATS = 34815;
    public static final int GL_PROGRAM_BINARY_LENGTH = 34625;
    public static final int GL_PROGRAM_BINARY_RETRIEVABLE_HINT = 33367;
    public static final int GL_QUERY_RESULT = 34918;
    public static final int GL_QUERY_RESULT_AVAILABLE = 34919;
    public static final int GL_R11F_G11F_B10F = 35898;
    public static final int GL_R16F = 33325;
    public static final int GL_R16I = 33331;
    public static final int GL_R16UI = 33332;
    public static final int GL_R32F = 33326;
    public static final int GL_R32I = 33333;
    public static final int GL_R32UI = 33334;
    public static final int GL_R8 = 33321;
    public static final int GL_R8I = 33329;
    public static final int GL_R8UI = 33330;
    public static final int GL_R8_SNORM = 36756;
    public static final int GL_RASTERIZER_DISCARD = 35977;
    public static final int GL_READ_BUFFER = 3074;
    public static final int GL_READ_FRAMEBUFFER = 36008;
    public static final int GL_READ_FRAMEBUFFER_BINDING = 36010;
    public static final int GL_RED = 6403;
    public static final int GL_RED_BITS = 3410;
    public static final int GL_RED_INTEGER = 36244;
    public static final int GL_RENDERBUFFER = 36161;
    public static final int GL_RENDERBUFFER_ALPHA_SIZE = 36179;
    public static final int GL_RENDERBUFFER_BINDING = 36007;
    public static final int GL_RENDERBUFFER_BLUE_SIZE = 36178;
    public static final int GL_RENDERBUFFER_DEPTH_SIZE = 36180;
    public static final int GL_RENDERBUFFER_GREEN_SIZE = 36177;
    public static final int GL_RENDERBUFFER_HEIGHT = 36163;
    public static final int GL_RENDERBUFFER_INTERNAL_FORMAT = 36164;
    public static final int GL_RENDERBUFFER_RED_SIZE = 36176;
    public static final int GL_RENDERBUFFER_SAMPLES = 36011;
    public static final int GL_RENDERBUFFER_STENCIL_SIZE = 36181;
    public static final int GL_RENDERBUFFER_WIDTH = 36162;
    public static final int GL_RENDERER = 7937;
    public static final int GL_REPEAT = 10497;
    public static final int GL_REPLACE = 7681;
    public static final int GL_RG = 33319;
    public static final int GL_RG16F = 33327;
    public static final int GL_RG16I = 33337;
    public static final int GL_RG16UI = 33338;
    public static final int GL_RG32F = 33328;
    public static final int GL_RG32I = 33339;
    public static final int GL_RG32UI = 33340;
    public static final int GL_RG8 = 33323;
    public static final int GL_RG8I = 33335;
    public static final int GL_RG8UI = 33336;
    public static final int GL_RG8_SNORM = 36757;
    public static final int GL_RGB = 6407;
    public static final int GL_RGB10_A2 = 32857;
    public static final int GL_RGB10_A2UI = 36975;
    public static final int GL_RGB16F = 34843;
    public static final int GL_RGB16I = 36233;
    public static final int GL_RGB16UI = 36215;
    public static final int GL_RGB32F = 34837;
    public static final int GL_RGB32I = 36227;
    public static final int GL_RGB32UI = 36209;
    public static final int GL_RGB565 = 36194;
    public static final int GL_RGB5_A1 = 32855;
    public static final int GL_RGB8 = 32849;
    public static final int GL_RGB8I = 36239;
    public static final int GL_RGB8UI = 36221;
    public static final int GL_RGB8_SNORM = 36758;
    public static final int GL_RGB9_E5 = 35901;
    public static final int GL_RGBA = 6408;
    public static final int GL_RGBA16F = 34842;
    public static final int GL_RGBA16I = 36232;
    public static final int GL_RGBA16UI = 36214;
    public static final int GL_RGBA32F = 34836;
    public static final int GL_RGBA32I = 36226;
    public static final int GL_RGBA32UI = 36208;
    public static final int GL_RGBA4 = 32854;
    public static final int GL_RGBA8 = 32856;
    public static final int GL_RGBA8I = 36238;
    public static final int GL_RGBA8UI = 36220;
    public static final int GL_RGBA8_SNORM = 36759;
    public static final int GL_RGBA_INTEGER = 36249;
    public static final int GL_RGB_INTEGER = 36248;
    public static final int GL_RG_INTEGER = 33320;
    public static final int GL_SAMPLER_2D = 35678;
    public static final int GL_SAMPLER_2D_ARRAY = 36289;
    public static final int GL_SAMPLER_2D_ARRAY_SHADOW = 36292;
    public static final int GL_SAMPLER_2D_SHADOW = 35682;
    public static final int GL_SAMPLER_3D = 35679;
    public static final int GL_SAMPLER_BINDING = 35097;
    public static final int GL_SAMPLER_CUBE = 35680;
    public static final int GL_SAMPLER_CUBE_SHADOW = 36293;
    public static final int GL_SAMPLES = 32937;
    public static final int GL_SAMPLE_ALPHA_TO_COVERAGE = 32926;
    public static final int GL_SAMPLE_BUFFERS = 32936;
    public static final int GL_SAMPLE_COVERAGE = 32928;
    public static final int GL_SAMPLE_COVERAGE_INVERT = 32939;
    public static final int GL_SAMPLE_COVERAGE_VALUE = 32938;
    public static final int GL_SCISSOR_BOX = 3088;
    public static final int GL_SCISSOR_TEST = 3089;
    public static final int GL_SEPARATE_ATTRIBS = 35981;
    public static final int GL_SHADER_BINARY_FORMATS = 36344;
    public static final int GL_SHADER_COMPILER = 36346;
    public static final int GL_SHADER_SOURCE_LENGTH = 35720;
    public static final int GL_SHADER_TYPE = 35663;
    public static final int GL_SHADING_LANGUAGE_VERSION = 35724;
    public static final int GL_SHORT = 5122;
    public static final int GL_SIGNALED = 37145;
    public static final int GL_SIGNED_NORMALIZED = 36764;
    public static final int GL_SRC_ALPHA = 770;
    public static final int GL_SRC_ALPHA_SATURATE = 776;
    public static final int GL_SRC_COLOR = 768;
    public static final int GL_SRGB = 35904;
    public static final int GL_SRGB8 = 35905;
    public static final int GL_SRGB8_ALPHA8 = 35907;
    public static final int GL_STATIC_COPY = 35046;
    public static final int GL_STATIC_DRAW = 35044;
    public static final int GL_STATIC_READ = 35045;
    public static final int GL_STENCIL = 6146;
    public static final int GL_STENCIL_ATTACHMENT = 36128;
    public static final int GL_STENCIL_BACK_FAIL = 34817;
    public static final int GL_STENCIL_BACK_FUNC = 34816;
    public static final int GL_STENCIL_BACK_PASS_DEPTH_FAIL = 34818;
    public static final int GL_STENCIL_BACK_PASS_DEPTH_PASS = 34819;
    public static final int GL_STENCIL_BACK_REF = 36003;
    public static final int GL_STENCIL_BACK_VALUE_MASK = 36004;
    public static final int GL_STENCIL_BACK_WRITEMASK = 36005;
    public static final int GL_STENCIL_BITS = 3415;
    public static final int GL_STENCIL_BUFFER_BIT = 1024;
    public static final int GL_STENCIL_CLEAR_VALUE = 2961;
    public static final int GL_STENCIL_FAIL = 2964;
    public static final int GL_STENCIL_FUNC = 2962;
    public static final int GL_STENCIL_INDEX = 6401;
    public static final int GL_STENCIL_INDEX8 = 36168;
    public static final int GL_STENCIL_PASS_DEPTH_FAIL = 2965;
    public static final int GL_STENCIL_PASS_DEPTH_PASS = 2966;
    public static final int GL_STENCIL_REF = 2967;
    public static final int GL_STENCIL_TEST = 2960;
    public static final int GL_STENCIL_VALUE_MASK = 2963;
    public static final int GL_STENCIL_WRITEMASK = 2968;
    public static final int GL_STREAM_COPY = 35042;
    public static final int GL_STREAM_DRAW = 35040;
    public static final int GL_STREAM_READ = 35041;
    public static final int GL_SUBPIXEL_BITS = 3408;
    public static final int GL_SYNC_CONDITION = 37139;
    public static final int GL_SYNC_FENCE = 37142;
    public static final int GL_SYNC_FLAGS = 37141;
    public static final int GL_SYNC_FLUSH_COMMANDS_BIT = 1;
    public static final int GL_SYNC_GPU_COMMANDS_COMPLETE = 37143;
    public static final int GL_SYNC_STATUS = 37140;
    public static final int GL_TEXTURE = 5890;
    public static final int GL_TEXTURE0 = 33984;
    public static final int GL_TEXTURE1 = 33985;
    public static final int GL_TEXTURE10 = 33994;
    public static final int GL_TEXTURE11 = 33995;
    public static final int GL_TEXTURE12 = 33996;
    public static final int GL_TEXTURE13 = 33997;
    public static final int GL_TEXTURE14 = 33998;
    public static final int GL_TEXTURE15 = 33999;
    public static final int GL_TEXTURE16 = 34000;
    public static final int GL_TEXTURE17 = 34001;
    public static final int GL_TEXTURE18 = 34002;
    public static final int GL_TEXTURE19 = 34003;
    public static final int GL_TEXTURE2 = 33986;
    public static final int GL_TEXTURE20 = 34004;
    public static final int GL_TEXTURE21 = 34005;
    public static final int GL_TEXTURE22 = 34006;
    public static final int GL_TEXTURE23 = 34007;
    public static final int GL_TEXTURE24 = 34008;
    public static final int GL_TEXTURE25 = 34009;
    public static final int GL_TEXTURE26 = 34010;
    public static final int GL_TEXTURE27 = 34011;
    public static final int GL_TEXTURE28 = 34012;
    public static final int GL_TEXTURE29 = 34013;
    public static final int GL_TEXTURE3 = 33987;
    public static final int GL_TEXTURE30 = 34014;
    public static final int GL_TEXTURE31 = 34015;
    public static final int GL_TEXTURE4 = 33988;
    public static final int GL_TEXTURE5 = 33989;
    public static final int GL_TEXTURE6 = 33990;
    public static final int GL_TEXTURE7 = 33991;
    public static final int GL_TEXTURE8 = 33992;
    public static final int GL_TEXTURE9 = 33993;
    public static final int GL_TEXTURE_2D = 3553;
    public static final int GL_TEXTURE_2D_ARRAY = 35866;
    public static final int GL_TEXTURE_3D = 32879;
    public static final int GL_TEXTURE_BASE_LEVEL = 33084;
    public static final int GL_TEXTURE_BINDING_2D = 32873;
    public static final int GL_TEXTURE_BINDING_2D_ARRAY = 35869;
    public static final int GL_TEXTURE_BINDING_3D = 32874;
    public static final int GL_TEXTURE_BINDING_CUBE_MAP = 34068;
    public static final int GL_TEXTURE_COMPARE_FUNC = 34893;
    public static final int GL_TEXTURE_COMPARE_MODE = 34892;
    public static final int GL_TEXTURE_CUBE_MAP = 34067;
    public static final int GL_TEXTURE_CUBE_MAP_NEGATIVE_X = 34070;
    public static final int GL_TEXTURE_CUBE_MAP_NEGATIVE_Y = 34072;
    public static final int GL_TEXTURE_CUBE_MAP_NEGATIVE_Z = 34074;
    public static final int GL_TEXTURE_CUBE_MAP_POSITIVE_X = 34069;
    public static final int GL_TEXTURE_CUBE_MAP_POSITIVE_Y = 34071;
    public static final int GL_TEXTURE_CUBE_MAP_POSITIVE_Z = 34073;
    public static final int GL_TEXTURE_IMMUTABLE_FORMAT = 37167;
    public static final int GL_TEXTURE_IMMUTABLE_LEVELS = 33503;
    public static final int GL_TEXTURE_MAG_FILTER = 10240;
    public static final int GL_TEXTURE_MAX_LEVEL = 33085;
    public static final int GL_TEXTURE_MAX_LOD = 33083;
    public static final int GL_TEXTURE_MIN_FILTER = 10241;
    public static final int GL_TEXTURE_MIN_LOD = 33082;
    public static final int GL_TEXTURE_SWIZZLE_A = 36421;
    public static final int GL_TEXTURE_SWIZZLE_B = 36420;
    public static final int GL_TEXTURE_SWIZZLE_G = 36419;
    public static final int GL_TEXTURE_SWIZZLE_R = 36418;
    public static final int GL_TEXTURE_WRAP_R = 32882;
    public static final int GL_TEXTURE_WRAP_S = 10242;
    public static final int GL_TEXTURE_WRAP_T = 10243;
    public static final int GL_TIMEOUT_EXPIRED = 37147;
    public static final int GL_TRANSFORM_FEEDBACK = 36386;
    public static final int GL_TRANSFORM_FEEDBACK_ACTIVE = 36388;
    public static final int GL_TRANSFORM_FEEDBACK_BINDING = 36389;
    public static final int GL_TRANSFORM_FEEDBACK_BUFFER = 35982;
    public static final int GL_TRANSFORM_FEEDBACK_BUFFER_BINDING = 35983;
    public static final int GL_TRANSFORM_FEEDBACK_BUFFER_MODE = 35967;
    public static final int GL_TRANSFORM_FEEDBACK_BUFFER_SIZE = 35973;
    public static final int GL_TRANSFORM_FEEDBACK_BUFFER_START = 35972;
    public static final int GL_TRANSFORM_FEEDBACK_PAUSED = 36387;
    public static final int GL_TRANSFORM_FEEDBACK_PRIMITIVES_WRITTEN = 35976;
    public static final int GL_TRANSFORM_FEEDBACK_VARYINGS = 35971;
    public static final int GL_TRANSFORM_FEEDBACK_VARYING_MAX_LENGTH = 35958;
    public static final int GL_TRIANGLES = 4;
    public static final int GL_TRIANGLE_FAN = 6;
    public static final int GL_TRIANGLE_STRIP = 5;
    public static final int GL_TRUE = 1;
    public static final int GL_UNIFORM_ARRAY_STRIDE = 35388;
    public static final int GL_UNIFORM_BLOCK_ACTIVE_UNIFORMS = 35394;
    public static final int GL_UNIFORM_BLOCK_ACTIVE_UNIFORM_INDICES = 35395;
    public static final int GL_UNIFORM_BLOCK_BINDING = 35391;
    public static final int GL_UNIFORM_BLOCK_DATA_SIZE = 35392;
    public static final int GL_UNIFORM_BLOCK_INDEX = 35386;
    public static final int GL_UNIFORM_BLOCK_NAME_LENGTH = 35393;
    public static final int GL_UNIFORM_BLOCK_REFERENCED_BY_FRAGMENT_SHADER = 35398;
    public static final int GL_UNIFORM_BLOCK_REFERENCED_BY_VERTEX_SHADER = 35396;
    public static final int GL_UNIFORM_BUFFER = 35345;
    public static final int GL_UNIFORM_BUFFER_BINDING = 35368;
    public static final int GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT = 35380;
    public static final int GL_UNIFORM_BUFFER_SIZE = 35370;
    public static final int GL_UNIFORM_BUFFER_START = 35369;
    public static final int GL_UNIFORM_IS_ROW_MAJOR = 35390;
    public static final int GL_UNIFORM_MATRIX_STRIDE = 35389;
    public static final int GL_UNIFORM_NAME_LENGTH = 35385;
    public static final int GL_UNIFORM_OFFSET = 35387;
    public static final int GL_UNIFORM_SIZE = 35384;
    public static final int GL_UNIFORM_TYPE = 35383;
    public static final int GL_UNPACK_ALIGNMENT = 3317;
    public static final int GL_UNPACK_IMAGE_HEIGHT = 32878;
    public static final int GL_UNPACK_ROW_LENGTH = 3314;
    public static final int GL_UNPACK_SKIP_IMAGES = 32877;
    public static final int GL_UNPACK_SKIP_PIXELS = 3316;
    public static final int GL_UNPACK_SKIP_ROWS = 3315;
    public static final int GL_UNSIGNALED = 37144;
    public static final int GL_UNSIGNED_BYTE = 5121;
    public static final int GL_UNSIGNED_INT = 5125;
    public static final int GL_UNSIGNED_INT_10F_11F_11F_REV = 35899;
    public static final int GL_UNSIGNED_INT_24_8 = 34042;
    public static final int GL_UNSIGNED_INT_2_10_10_10_REV = 33640;
    public static final int GL_UNSIGNED_INT_5_9_9_9_REV = 35902;
    public static final int GL_UNSIGNED_INT_SAMPLER_2D = 36306;
    public static final int GL_UNSIGNED_INT_SAMPLER_2D_ARRAY = 36311;
    public static final int GL_UNSIGNED_INT_SAMPLER_3D = 36307;
    public static final int GL_UNSIGNED_INT_SAMPLER_CUBE = 36308;
    public static final int GL_UNSIGNED_INT_VEC2 = 36294;
    public static final int GL_UNSIGNED_INT_VEC3 = 36295;
    public static final int GL_UNSIGNED_INT_VEC4 = 36296;
    public static final int GL_UNSIGNED_NORMALIZED = 35863;
    public static final int GL_UNSIGNED_SHORT = 5123;
    public static final int GL_UNSIGNED_SHORT_4_4_4_4 = 32819;
    public static final int GL_UNSIGNED_SHORT_5_5_5_1 = 32820;
    public static final int GL_UNSIGNED_SHORT_5_6_5 = 33635;
    public static final int GL_VALIDATE_STATUS = 35715;
    public static final int GL_VENDOR = 7936;
    public static final int GL_VERSION = 7938;
    public static final int GL_VERTEX_ARRAY_BINDING = 34229;
    public static final int GL_VERTEX_ATTRIB_ARRAY_BUFFER_BINDING = 34975;
    public static final int GL_VERTEX_ATTRIB_ARRAY_DIVISOR = 35070;
    public static final int GL_VERTEX_ATTRIB_ARRAY_ENABLED = 34338;
    public static final int GL_VERTEX_ATTRIB_ARRAY_INTEGER = 35069;
    public static final int GL_VERTEX_ATTRIB_ARRAY_NORMALIZED = 34922;
    public static final int GL_VERTEX_ATTRIB_ARRAY_POINTER = 34373;
    public static final int GL_VERTEX_ATTRIB_ARRAY_SIZE = 34339;
    public static final int GL_VERTEX_ATTRIB_ARRAY_STRIDE = 34340;
    public static final int GL_VERTEX_ATTRIB_ARRAY_TYPE = 34341;
    public static final int GL_VERTEX_SHADER = 35633;
    public static final int GL_VIEWPORT = 2978;
    public static final int GL_WAIT_FAILED = 37149;
    public static final int GL_ZERO = 0;
    private static long a(Buffer b) { return b == null ? 0L : MemoryUtil.memAddress(b) + 0L; }
    private static float[] sl(float[] v, int off, int n) { if (off == 0 && v.length == n) return v; float[] r = new float[n]; System.arraycopy(v, off, r, 0, n); return r; }
    private static int[] sl(int[] v, int off, int n) { if (off == 0 && v.length == n) return v; int[] r = new int[n]; System.arraycopy(v, off, r, 0, n); return r; }
    public static boolean glUnmapBuffer(int p0) { return GL43C.glUnmapBuffer(p0); }
    public static int glCheckFramebufferStatus(int p0) { return GL43C.glCheckFramebufferStatus(p0); }
    public static int glCreateProgram() { return GL43C.glCreateProgram(); }
    public static int glCreateShader(int p0) { return GL43C.glCreateShader(p0); }
    public static int glGetError() { return GL43C.glGetError(); }
    public static int glGetUniformLocation(int p0, java.lang.String p1) { return GL43C.glGetUniformLocation(p0, p1); }
    public static java.lang.String glGetProgramInfoLog(int p0) { return GL43C.glGetProgramInfoLog(p0); }
    public static java.lang.String glGetShaderInfoLog(int p0) { return GL43C.glGetShaderInfoLog(p0); }
    public static java.lang.String glGetString(int p0) { return GL43C.glGetString(p0); }
    public static java.nio.Buffer glMapBufferRange(int p0, int p1, int p2, int p3) { return GL43C.glMapBufferRange(p0, p1, p2, p3); }
    public static void glActiveTexture(int p0) { GL43C.glActiveTexture(p0); }
    public static void glAttachShader(int p0, int p1) { GL43C.glAttachShader(p0, p1); }
    public static void glBindBuffer(int p0, int p1) { GL43C.glBindBuffer(p0, p1); }
    public static void glBindFramebuffer(int p0, int p1) { GL43C.glBindFramebuffer(p0, p1); }
    public static void glBindRenderbuffer(int p0, int p1) { GL43C.glBindRenderbuffer(p0, p1); }
    public static void glBindTexture(int p0, int p1) { GL43C.glBindTexture(p0, p1); }
    public static void glBindVertexArray(int p0) { GL43C.glBindVertexArray(p0); }
    public static void glBlendEquation(int p0) { GL43C.glBlendEquation(p0); }
    public static void glBlendFunc(int p0, int p1) { GL43C.glBlendFunc(p0, p1); }
    public static void glBlendFuncSeparate(int p0, int p1, int p2, int p3) { GL43C.glBlendFuncSeparate(p0, p1, p2, p3); }
    public static void glBlitFramebuffer(int p0, int p1, int p2, int p3, int p4, int p5, int p6, int p7, int p8, int p9) { GL43C.glBlitFramebuffer(p0, p1, p2, p3, p4, p5, p6, p7, p8, p9); }
    // the game now hands plain (heap) float buffers for the big city meshes (no direct buffers on Android, see
    // TileStreamer.directFloats): copy those through a temporary direct one
    private static java.nio.FloatBuffer heapCopy(Buffer b) {
        java.nio.FloatBuffer f = (java.nio.FloatBuffer) b; java.nio.FloatBuffer d = MemoryUtil.memAllocFloat(f.remaining());
        d.put(f.duplicate()); d.flip(); return d;
    }
    public static void glBufferData(int p0, int p1, java.nio.Buffer p2, int p3) {
        if (p2 != null && !p2.isDirect()) { java.nio.FloatBuffer d = heapCopy(p2); try { GL43C.nglBufferData(p0, p1, MemoryUtil.memAddress(d), p3); } finally { MemoryUtil.memFree(d); } return; }
        GL43C.nglBufferData(p0, p1, a(p2), p3);
    }
    public static void glBufferSubData(int p0, int p1, int p2, java.nio.Buffer p3) {
        if (p3 != null && !p3.isDirect()) { java.nio.FloatBuffer d = heapCopy(p3); try { GL43C.nglBufferSubData(p0, p1, p2, MemoryUtil.memAddress(d)); } finally { MemoryUtil.memFree(d); } return; }
        GL43C.nglBufferSubData(p0, p1, p2, a(p3));
    }
    public static void glClear(int p0) { GL43C.glClear(p0); }
    public static void glClearColor(float p0, float p1, float p2, float p3) { GL43C.glClearColor(p0, p1, p2, p3); }
    public static void glClearDepthf(float p0) { GL43C.glClearDepthf(p0); }
    public static void glColorMask(boolean p0, boolean p1, boolean p2, boolean p3) { GL43C.glColorMask(p0, p1, p2, p3); }
    public static void glCompileShader(int p0) { GL43C.glCompileShader(p0); }
    public static void glCompressedTexImage2D(int p0, int p1, int p2, int p3, int p4, int p5, int p6, java.nio.Buffer p7) { GL43C.nglCompressedTexImage2D(p0, p1, p2, p3, p4, p5, p6, a(p7)); }
    public static void glCompressedTexSubImage3D(int p0, int p1, int p2, int p3, int p4, int p5, int p6, int p7, int p8, int p9, int p10) { GL43C.nglCompressedTexSubImage3D(p0, p1, p2, p3, p4, p5, p6, p7, p8, p9, (long) p10); }
    public static void glCompressedTexSubImage3D(int p0, int p1, int p2, int p3, int p4, int p5, int p6, int p7, int p8, int p9, java.nio.Buffer p10) { GL43C.nglCompressedTexSubImage3D(p0, p1, p2, p3, p4, p5, p6, p7, p8, p9, a(p10)); }
    public static void glCullFace(int p0) { GL43C.glCullFace(p0); }
    public static void glDeleteBuffers(int p0, int[] p1, int p2) { for (int i = 0; i < p0; i++) GL43C.glDeleteBuffers(p1[p2 + i]); }
    public static void glDeleteBuffers(int p0, java.nio.IntBuffer p1) { for (int i = 0; i < p0; i++) GL43C.glDeleteBuffers(p1.get(p1.position() + i)); }
    public static void glDeleteFramebuffers(int p0, int[] p1, int p2) { for (int i = 0; i < p0; i++) GL43C.glDeleteFramebuffers(p1[p2 + i]); }
    public static void glDeleteFramebuffers(int p0, java.nio.IntBuffer p1) { for (int i = 0; i < p0; i++) GL43C.glDeleteFramebuffers(p1.get(p1.position() + i)); }
    public static void glDeleteProgram(int p0) { GL43C.glDeleteProgram(p0); }
    public static void glDeleteRenderbuffers(int p0, int[] p1, int p2) { for (int i = 0; i < p0; i++) GL43C.glDeleteRenderbuffers(p1[p2 + i]); }
    public static void glDeleteRenderbuffers(int p0, java.nio.IntBuffer p1) { for (int i = 0; i < p0; i++) GL43C.glDeleteRenderbuffers(p1.get(p1.position() + i)); }
    public static void glDeleteShader(int p0) { GL43C.glDeleteShader(p0); }
    public static void glDeleteTextures(int p0, int[] p1, int p2) { for (int i = 0; i < p0; i++) GL43C.glDeleteTextures(p1[p2 + i]); }
    public static void glDeleteTextures(int p0, java.nio.IntBuffer p1) { for (int i = 0; i < p0; i++) GL43C.glDeleteTextures(p1.get(p1.position() + i)); }
    public static void glDeleteVertexArrays(int p0, int[] p1, int p2) { for (int i = 0; i < p0; i++) GL43C.glDeleteVertexArrays(p1[p2 + i]); }
    public static void glDeleteVertexArrays(int p0, java.nio.IntBuffer p1) { for (int i = 0; i < p0; i++) GL43C.glDeleteVertexArrays(p1.get(p1.position() + i)); }
    public static void glDepthFunc(int p0) { GL43C.glDepthFunc(p0); }
    public static void glDepthMask(boolean p0) { GL43C.glDepthMask(p0); }
    public static void glDepthRangef(float p0, float p1) { GL43C.glDepthRangef(p0, p1); }
    public static void glDisable(int p0) { GL43C.glDisable(p0); }
    public static void glDisableVertexAttribArray(int p0) { GL43C.glDisableVertexAttribArray(p0); }
    public static void glDrawArrays(int p0, int p1, int p2) { GL43C.glDrawArrays(p0, p1, p2); }
    public static void glDrawArraysInstanced(int p0, int p1, int p2, int p3) { GL43C.glDrawArraysInstanced(p0, p1, p2, p3); }
    public static void glDrawBuffers(int p0, int[] p1, int p2) { GL43C.glDrawBuffers(sl(p1, p2, p0)); }
    public static void glDrawBuffers(int p0, java.nio.IntBuffer p1) { int[] r = new int[p0]; for (int i = 0; i < p0; i++) r[i] = p1.get(p1.position() + i); GL43C.glDrawBuffers(r); }
    public static void glDrawElements(int p0, int p1, int p2, int p3) { GL43C.nglDrawElements(p0, p1, p2, (long) p3); }
    public static void glDrawElements(int p0, int p1, int p2, java.nio.Buffer p3) { GL43C.nglDrawElements(p0, p1, p2, a(p3)); }
    public static void glEnable(int p0) { GL43C.glEnable(p0); }
    public static void glEnableVertexAttribArray(int p0) { GL43C.glEnableVertexAttribArray(p0); }
    public static void glFinish() { GL43C.glFinish(); }
    public static void glFlush() { GL43C.glFlush(); }
    public static void glFramebufferRenderbuffer(int p0, int p1, int p2, int p3) { GL43C.glFramebufferRenderbuffer(p0, p1, p2, p3); }
    public static void glFramebufferTexture2D(int p0, int p1, int p2, int p3, int p4) { GL43C.glFramebufferTexture2D(p0, p1, p2, p3, p4); }
    public static void glFrontFace(int p0) { GL43C.glFrontFace(p0); }
    public static void glGenBuffers(int p0, int[] p1, int p2) { for (int i = 0; i < p0; i++) p1[p2 + i] = GL43C.glGenBuffers(); }
    public static void glGenBuffers(int p0, java.nio.IntBuffer p1) { for (int i = 0; i < p0; i++) p1.put(p1.position() + i, GL43C.glGenBuffers()); }
    public static void glGenFramebuffers(int p0, int[] p1, int p2) { for (int i = 0; i < p0; i++) p1[p2 + i] = GL43C.glGenFramebuffers(); }
    public static void glGenFramebuffers(int p0, java.nio.IntBuffer p1) { for (int i = 0; i < p0; i++) p1.put(p1.position() + i, GL43C.glGenFramebuffers()); }
    public static void glGenQueries(int p0, int[] p1, int p2) { for (int i = 0; i < p0; i++) p1[p2 + i] = GL43C.glGenQueries(); }
    public static void glGenQueries(int p0, java.nio.IntBuffer p1) { for (int i = 0; i < p0; i++) p1.put(p1.position() + i, GL43C.glGenQueries()); }
    public static void glGenRenderbuffers(int p0, int[] p1, int p2) { for (int i = 0; i < p0; i++) p1[p2 + i] = GL43C.glGenRenderbuffers(); }
    public static void glGenRenderbuffers(int p0, java.nio.IntBuffer p1) { for (int i = 0; i < p0; i++) p1.put(p1.position() + i, GL43C.glGenRenderbuffers()); }
    public static void glGenTextures(int p0, int[] p1, int p2) { for (int i = 0; i < p0; i++) p1[p2 + i] = GL43C.glGenTextures(); }
    public static void glGenTextures(int p0, java.nio.IntBuffer p1) { for (int i = 0; i < p0; i++) p1.put(p1.position() + i, GL43C.glGenTextures()); }
    public static void glGenVertexArrays(int p0, int[] p1, int p2) { for (int i = 0; i < p0; i++) p1[p2 + i] = GL43C.glGenVertexArrays(); }
    public static void glGenVertexArrays(int p0, java.nio.IntBuffer p1) { for (int i = 0; i < p0; i++) p1.put(p1.position() + i, GL43C.glGenVertexArrays()); }
    public static void glGenerateMipmap(int p0) { GL43C.glGenerateMipmap(p0); }
    public static void glGetFloatv(int p0, float[] p1, int p2) { float[] r = new float[16]; GL43C.glGetFloatv(p0, r); p1[p2] = r[0]; }
    public static void glGetFloatv(int p0, java.nio.FloatBuffer p1) { GL43C.glGetFloatv(p0, p1); }
    public static void glGetIntegerv(int p0, int[] p1, int p2) { int[] r = new int[16]; GL43C.glGetIntegerv(p0, r); p1[p2] = r[0]; }
    public static void glGetIntegerv(int p0, java.nio.IntBuffer p1) { GL43C.glGetIntegerv(p0, p1); }
    public static void glGetProgramiv(int p0, int p1, int[] p2, int p3) { p2[p3] = GL43C.glGetProgrami(p0, p1); }
    public static void glGetProgramiv(int p0, int p1, java.nio.IntBuffer p2) { p2.put(p2.position(), GL43C.glGetProgrami(p0, p1)); }
    public static void glGetShaderiv(int p0, int p1, int[] p2, int p3) { p2[p3] = GL43C.glGetShaderi(p0, p1); }
    public static void glGetShaderiv(int p0, int p1, java.nio.IntBuffer p2) { p2.put(p2.position(), GL43C.glGetShaderi(p0, p1)); }
    public static void glInvalidateFramebuffer(int p0, int p1, int[] p2, int p3) { GL43C.glInvalidateFramebuffer(p0, sl(p2, p3, p1)); }
    public static void glInvalidateFramebuffer(int p0, int p1, java.nio.IntBuffer p2) { int[] r = new int[p1]; for (int i = 0; i < p1; i++) r[i] = p2.get(p2.position() + i); GL43C.glInvalidateFramebuffer(p0, r); }
    public static void glLineWidth(float p0) { GL43C.glLineWidth(p0); }
    public static void glLinkProgram(int p0) { GL43C.glLinkProgram(p0); }
    public static void glPixelStorei(int p0, int p1) { GL43C.glPixelStorei(p0, p1); }
    public static void glPolygonOffset(float p0, float p1) { GL43C.glPolygonOffset(p0, p1); }
    public static void glReadBuffer(int p0) { GL43C.glReadBuffer(p0); }
    public static void glReadPixels(int p0, int p1, int p2, int p3, int p4, int p5, int p6) { GL43C.nglReadPixels(p0, p1, p2, p3, p4, p5, (long) p6); }
    public static void glReadPixels(int p0, int p1, int p2, int p3, int p4, int p5, java.nio.Buffer p6) { GL43C.nglReadPixels(p0, p1, p2, p3, p4, p5, a(p6)); }
    public static void glRenderbufferStorage(int p0, int p1, int p2, int p3) { GL43C.glRenderbufferStorage(p0, p1, p2, p3); }
    public static void glScissor(int p0, int p1, int p2, int p3) { GL43C.glScissor(p0, p1, p2, p3); }
    public static void glShaderSource(int p0, java.lang.String p1) { GL43C.glShaderSource(p0, p1); }
    public static void glTexImage2D(int p0, int p1, int p2, int p3, int p4, int p5, int p6, int p7, java.nio.Buffer p8) { GL43C.nglTexImage2D(p0, p1, p2, p3, p4, p5, p6, p7, a(p8)); }
    public static void glTexImage3D(int p0, int p1, int p2, int p3, int p4, int p5, int p6, int p7, int p8, int p9) { GL43C.nglTexImage3D(p0, p1, p2, p3, p4, p5, p6, p7, p8, (long) p9); }
    public static void glTexImage3D(int p0, int p1, int p2, int p3, int p4, int p5, int p6, int p7, int p8, java.nio.Buffer p9) { GL43C.nglTexImage3D(p0, p1, p2, p3, p4, p5, p6, p7, p8, a(p9)); }
    public static void glTexParameterf(int p0, int p1, float p2) { GL43C.glTexParameterf(p0, p1, p2); }
    public static void glTexParameteri(int p0, int p1, int p2) { GL43C.glTexParameteri(p0, p1, p2); }
    public static void glTexStorage3D(int p0, int p1, int p2, int p3, int p4, int p5) { GL43C.glTexStorage3D(p0, p1, p2, p3, p4, p5); }
    public static void glTexSubImage3D(int p0, int p1, int p2, int p3, int p4, int p5, int p6, int p7, int p8, int p9, int p10) { GL43C.nglTexSubImage3D(p0, p1, p2, p3, p4, p5, p6, p7, p8, p9, (long) p10); }
    public static void glTexSubImage3D(int p0, int p1, int p2, int p3, int p4, int p5, int p6, int p7, int p8, int p9, java.nio.Buffer p10) { GL43C.nglTexSubImage3D(p0, p1, p2, p3, p4, p5, p6, p7, p8, p9, a(p10)); }
    public static void glUniform1f(int p0, float p1) { GL43C.glUniform1f(p0, p1); }
    public static void glUniform1fv(int p0, int p1, float[] p2, int p3) { GL43C.glUniform1fv(p0, sl(p2, p3, p1 * 1)); }
    public static void glUniform1fv(int p0, int p1, java.nio.FloatBuffer p2) { float[] r = new float[p1 * 1]; for (int i = 0; i < r.length; i++) r[i] = p2.get(p2.position() + i); GL43C.glUniform1fv(p0, r); }
    public static void glUniform1i(int p0, int p1) { GL43C.glUniform1i(p0, p1); }
    public static void glUniform1iv(int p0, int p1, int[] p2, int p3) { GL43C.glUniform1iv(p0, sl(p2, p3, p1 * 1)); }
    public static void glUniform1iv(int p0, int p1, java.nio.IntBuffer p2) { int[] r = new int[p1 * 1]; for (int i = 0; i < r.length; i++) r[i] = p2.get(p2.position() + i); GL43C.glUniform1iv(p0, r); }
    public static void glUniform2f(int p0, float p1, float p2) { GL43C.glUniform2f(p0, p1, p2); }
    public static void glUniform2fv(int p0, int p1, float[] p2, int p3) { GL43C.glUniform2fv(p0, sl(p2, p3, p1 * 2)); }
    public static void glUniform2fv(int p0, int p1, java.nio.FloatBuffer p2) { float[] r = new float[p1 * 2]; for (int i = 0; i < r.length; i++) r[i] = p2.get(p2.position() + i); GL43C.glUniform2fv(p0, r); }
    public static void glUniform3f(int p0, float p1, float p2, float p3) { GL43C.glUniform3f(p0, p1, p2, p3); }
    public static void glUniform3fv(int p0, int p1, float[] p2, int p3) { GL43C.glUniform3fv(p0, sl(p2, p3, p1 * 3)); }
    public static void glUniform3fv(int p0, int p1, java.nio.FloatBuffer p2) { float[] r = new float[p1 * 3]; for (int i = 0; i < r.length; i++) r[i] = p2.get(p2.position() + i); GL43C.glUniform3fv(p0, r); }
    public static void glUniform4f(int p0, float p1, float p2, float p3, float p4) { GL43C.glUniform4f(p0, p1, p2, p3, p4); }
    public static void glUniform4fv(int p0, int p1, float[] p2, int p3) { GL43C.glUniform4fv(p0, sl(p2, p3, p1 * 4)); }
    public static void glUniform4fv(int p0, int p1, java.nio.FloatBuffer p2) { float[] r = new float[p1 * 4]; for (int i = 0; i < r.length; i++) r[i] = p2.get(p2.position() + i); GL43C.glUniform4fv(p0, r); }
    public static void glUniformMatrix3fv(int p0, int p1, boolean p2, float[] p3, int p4) { GL43C.glUniformMatrix3fv(p0, p2, sl(p3, p4, p1 * 9)); }
    public static void glUniformMatrix3fv(int p0, int p1, boolean p2, java.nio.FloatBuffer p3) { float[] r = new float[p1 * 9]; for (int i = 0; i < r.length; i++) r[i] = p3.get(p3.position() + i); GL43C.glUniformMatrix3fv(p0, p2, r); }
    public static void glUniformMatrix4fv(int p0, int p1, boolean p2, float[] p3, int p4) { GL43C.glUniformMatrix4fv(p0, p2, sl(p3, p4, p1 * 16)); }
    public static void glUniformMatrix4fv(int p0, int p1, boolean p2, java.nio.FloatBuffer p3) { float[] r = new float[p1 * 16]; for (int i = 0; i < r.length; i++) r[i] = p3.get(p3.position() + i); GL43C.glUniformMatrix4fv(p0, p2, r); }
    public static void glUseProgram(int p0) { GL43C.glUseProgram(p0); }
    public static void glVertexAttribDivisor(int p0, int p1) { GL43C.glVertexAttribDivisor(p0, p1); }
    public static void glVertexAttribIPointer(int p0, int p1, int p2, int p3, int p4) { GL43C.glVertexAttribIPointer(p0, p1, p2, p3, (long) p4); }
    public static void glVertexAttribIPointer(int p0, int p1, int p2, int p3, java.nio.Buffer p4) { GL43C.nglVertexAttribIPointer(p0, p1, p2, p3, a(p4)); }
    public static void glVertexAttribPointer(int p0, int p1, int p2, boolean p3, int p4, int p5) { GL43C.glVertexAttribPointer(p0, p1, p2, p3, p4, (long) p5); }
    public static void glVertexAttribPointer(int p0, int p1, int p2, boolean p3, int p4, java.nio.Buffer p5) { GL43C.nglVertexAttribPointer(p0, p1, p2, p3, p4, a(p5)); }
    public static void glViewport(int p0, int p1, int p2, int p3) { GL43C.glViewport(p0, p1, p2, p3); }
}
