//
//  Generated file. Do not edit.
//

// clang-format off

#import "GeneratedPluginRegistrant.h"

#if __has_include(<liquid_glass_widgets/LiquidGlassWidgetsPlugin.h>)
#import <liquid_glass_widgets/LiquidGlassWidgetsPlugin.h>
#else
@import liquid_glass_widgets;
#endif

#if __has_include(<sqflite_darwin/SqflitePlugin.h>)
#import <sqflite_darwin/SqflitePlugin.h>
#else
@import sqflite_darwin;
#endif

@implementation GeneratedPluginRegistrant

+ (void)registerWithRegistry:(NSObject<FlutterPluginRegistry>*)registry {
  [LiquidGlassWidgetsPlugin registerWithRegistrar:[registry registrarForPlugin:@"LiquidGlassWidgetsPlugin"]];
  [SqflitePlugin registerWithRegistrar:[registry registrarForPlugin:@"SqflitePlugin"]];
}

@end
