// UNTESTED: never compiled (written on Windows without a macOS SDK). See native_darwin.go.

//go:build darwin && !ios

#import <AppKit/AppKit.h>
#import <objc/runtime.h>
#include <stdlib.h>
#include <string.h>
#include "_cgo_export.h"

// ex5ClipPNG copies the clipboard picture as PNG into a malloc'ed buffer the caller frees.
// Returns 1 when a picture was found.
int ex5ClipPNG(void **data, size_t *len) {
	@autoreleasepool {
		NSPasteboard *pb = [NSPasteboard generalPasteboard];
		NSData *png = [pb dataForType:NSPasteboardTypePNG];
		if (png == nil) {
			NSData *tiff = [pb dataForType:NSPasteboardTypeTIFF];
			if (tiff != nil) {
				NSBitmapImageRep *rep = [NSBitmapImageRep imageRepWithData:tiff];
				png = [rep representationUsingType:NSBitmapImageFileTypePNG properties:@{}];
			}
		}
		if (png == nil || png.length == 0) {
			return 0;
		}
		void *buf = malloc(png.length);
		if (buf == NULL) {
			return 0;
		}
		memcpy(buf, png.bytes, png.length);
		*data = buf;
		*len = png.length;
		return 1;
	}
}

static NSDragOperation ex5DraggingEntered(id self, SEL _cmd, id<NSDraggingInfo> info) {
	return NSDragOperationCopy;
}

static BOOL ex5PerformDrag(id self, SEL _cmd, id<NSDraggingInfo> info) {
	@autoreleasepool {
		NSPasteboard *pb = [info draggingPasteboard];
		NSArray<NSURL *> *urls = [pb readObjectsForClasses:@[ [NSURL class] ]
		                                           options:@{NSPasteboardURLReadingFileURLsOnlyKey : @YES}];
		NSMutableString *list = [NSMutableString string];
		for (NSURL *u in urls) {
			if (u.path != nil) {
				[list appendString:u.path];
				[list appendString:@"\n"];
			}
		}
		if (list.length == 0) {
			return NO;
		}
		ex5DropPaths((char *)[list UTF8String]);
		return YES;
	}
}

// ex5DropAttach adds the NSDraggingDestination methods to the class of Gio's view and registers
// it for file URLs. class_addMethod leaves a method the class already has untouched.
void ex5DropAttach(uintptr_t viewRef) {
	NSView *view = (__bridge NSView *)(void *)viewRef;
	Class cls = [view class];
	char enter[16], perform[16];
	snprintf(enter, sizeof enter, "%s%s%s%s", @encode(NSDragOperation), @encode(id), @encode(SEL), @encode(id));
	snprintf(perform, sizeof perform, "%s%s%s%s", @encode(BOOL), @encode(id), @encode(SEL), @encode(id));
	class_addMethod(cls, @selector(draggingEntered:), (IMP)ex5DraggingEntered, enter);
	class_addMethod(cls, @selector(draggingUpdated:), (IMP)ex5DraggingEntered, enter);
	class_addMethod(cls, @selector(performDragOperation:), (IMP)ex5PerformDrag, perform);
	[view registerForDraggedTypes:@[ NSPasteboardTypeFileURL ]];
}
