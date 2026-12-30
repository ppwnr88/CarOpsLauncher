"""Build the Xpander meshes and road sheets in Blender 5.x.

blender -b -t 6 -P tools/xpander-models.py -- /path/to/asset-output [model]
"""

import gzip
import math
from pathlib import Path
import struct
import sys

import bpy
from mathutils import Vector

# Color, exterior family, black roof, hybrid trim, smoked lamps, lower aero kit.
MODELS = {
    "cross-2026": ("50555A", "cross", False, True, True, False),
    "hev-2026": ("AEB8C1", "standard", False, True, True, False),
    "cross-play": ("606752", "cross", True, True, True, False),
    "hev-play": ("E5E7EB", "standard", True, True, True, True),
    "cross-2024": ("6E818F", "cross", False, True, False, False),
    "hev-2024": ("A8B5B8", "standard", False, True, False, False),
    "cross-2023": ("BD622D", "cross", True, False, False, False),
    "facelift": ("B5BDC4", "standard", False, False, False, False),
    "special": ("E3E7EB", "early", True, False, False, True),
    "passion-red": ("A52A34", "early", True, False, False, True),
    "cross-2020": ("BE6C38", "early-cross", False, False, False, False),
    "original": ("AAB1B9", "early", False, False, False, False),
}
COLS = ROWS = 6
CELL_W, CELL_H = 336, 258
ROAD_ANGLES = tuple(-21 + i * 1.4 for i in range(31))
EXPORT_MAGIC = b"XPD1"


def material(name, hex_code, metallic=0, roughness=0.38, emission=0):
    rgba = tuple((int(hex_code[i : i + 2], 16) / 255) ** 2.2 for i in (0, 2, 4)) + (1,)
    mat = bpy.data.materials.new(name)
    mat.diffuse_color = rgba
    mat.use_nodes = True
    bsdf = next(node for node in mat.node_tree.nodes if node.type == "BSDF_PRINCIPLED")
    bsdf.inputs["Base Color"].default_value = rgba
    bsdf.inputs["Metallic"].default_value = metallic
    bsdf.inputs["Roughness"].default_value = roughness
    bsdf.inputs["Coat Weight"].default_value = metallic * 0.62
    bsdf.inputs["Emission Color"].default_value = rgba
    bsdf.inputs["Emission Strength"].default_value = emission
    mat["export"] = (*rgba[:3], metallic, emission)
    return mat


class Car:
    def __init__(self, name, spec):
        color, family, black_roof, hybrid, smoked, aero = spec
        self.name = name
        self.cross_2026 = name == "cross-2026"
        self.collection = bpy.data.collections.new(name)
        bpy.context.scene.collection.children.link(self.collection)
        self.cross = "cross" in family
        self.early = "early" in family
        self.body = material("Exterior paint", color, 0.39, 0.28)
        self.roof = (
            material("Gloss roof", "24282D", 0.41, 0.24) if black_roof else self.body
        )
        self.glass = material("Tinted glass", "263640", 0.28, 0.17)
        self.pillar = material("Piano black", "22252A", 0.22, 0.25)
        self.trim = material("Textured cladding", "33383E", 0.06, 0.54)
        self.rubber = material("Tire rubber", "20252A", 0.02, 0.75)
        self.tread = material("Tread grooves", "32383C", 0, 0.65)
        self.silver = material("Brushed silver", "BEC6CE", 0.7, 0.28)
        self.rim = material("Dark diamond-cut alloy", "6D7985", 0.72, 0.28)
        self.dr = material("DRL and white lenses", "D9EFF5", 0.26, 0.22, 0.38)
        self.lens = material(
            "Taillamp lenses", "402932" if smoked else "96212D", 0.38, 0.27
        )
        self.red = material(
            "LED running lights",
            "B52B37" if self.cross_2026 else "FF3645",
            0.18,
            0.26,
            0.12 if self.cross_2026 else 0.65,
        )
        self.reflector = material("Rear reflectors", "BA3035", 0.19, 0.29, 0.08)
        self.blue = material("Hybrid accent", "365E83", 0.38, 0.32)
        self.axles = (-1.345, 1.425)
        self.width = 0.885 if self.cross else 0.865
        self.ground = 0.365 if self.cross else 0.345
        self.hatch = 2.263
        self.bodywork()
        self.cabin()
        self.wheels()
        self.details(hybrid, aero)

    def mesh(self, name, vertices, faces, mat, smooth=False):
        mesh = bpy.data.meshes.new(name)
        mesh.from_pydata(vertices, [], faces)
        mesh.update()
        obj = bpy.data.objects.new(name, mesh)
        self.collection.objects.link(obj)
        obj.data.materials.append(mat)
        if smooth:
            for polygon in mesh.polygons:
                polygon.use_smooth = True
        return obj

    def move_here(self, obj):
        for collection in list(obj.users_collection):
            collection.objects.unlink(obj)
        self.collection.objects.link(obj)
        return obj

    def soften(self, obj, radius):
        if radius:
            bevel = obj.modifiers.new("Panel radii", "BEVEL")
            bevel.width = radius
            bevel.segments = 2
            normals = obj.modifiers.new("Panel normals", "WEIGHTED_NORMAL")
            normals.keep_sharp = True
        return obj

    def box(self, name, center, size, mat, radius=0.02, rotate=0):
        x, y, z = (value / 2 for value in size)
        vertices = [
            (-x, -y, -z),
            (x, -y, -z),
            (x, y, -z),
            (-x, y, -z),
            (-x, -y, z),
            (x, -y, z),
            (x, y, z),
            (-x, y, z),
        ]
        obj = self.mesh(
            name,
            vertices,
            [
                (3, 2, 1, 0),
                (4, 5, 6, 7),
                (0, 1, 5, 4),
                (1, 2, 6, 5),
                (2, 3, 7, 6),
                (3, 0, 4, 7),
            ],
            mat,
        )
        obj.location = center
        obj.rotation_euler.z = rotate
        return self.soften(obj, radius)

    def strip(self, name, points, radius, mat):
        curve = bpy.data.curves.new(name, "CURVE")
        curve.dimensions = "3D"
        curve.resolution_u = 1
        curve.bevel_resolution = 1
        curve.bevel_depth = radius
        curve.use_fill_caps = True
        path = curve.splines.new("POLY")
        path.points.add(len(points) - 1)
        for dst, xyz in zip(path.points, points):
            dst.co = (*xyz, 1)
        obj = bpy.data.objects.new(name, curve)
        self.collection.objects.link(obj)
        obj.data.materials.append(mat)
        return obj

    def panel(self, name, points, mat, thickness=0.006):
        obj = self.mesh(name, points, [tuple(range(len(points)))], mat)
        solid = obj.modifiers.new("Panel thickness", "SOLIDIFY")
        solid.thickness = thickness
        return obj

    def end_panel(self, name, path, end, mat, depth=0.009):
        return self.panel(name, [(x, end, z) for x, z in path], mat, depth)

    def loft(self, name, stations, mat):
        count = len(stations[0][1])
        vertices = [(x, y, z) for y, profile in stations for x, z in profile]
        faces = [tuple(reversed(range(count)))]
        for row in range(len(stations) - 1):
            for col in range(count):
                a = row * count + col
                b = row * count + (col + 1) % count
                faces.append((a, b, b + count, a + count))
        faces.append(tuple(range(len(vertices) - count, len(vertices))))
        obj = self.mesh(
            name, vertices, [tuple(reversed(face)) for face in faces], mat, True
        )
        # Keep the long body sections smooth and the bumper end caps planar.
        obj.data.polygons[0].use_smooth = False
        obj.data.polygons[-1].use_smooth = False
        return obj

    def bodywork(self):
        dimensions = [
            (-2.285, 0.68, 0.732, 0.705, 0.971, 1.049),
            (-2.24, 0.78, 0.83, 0.786, 1.013, 1.099),
            (-2.07, 0.84, 0.865, 0.82, 1.056, 1.143),
            (-1.72, 0.875, 0.89, 0.835, 0.94, 1.165),
            (-1.38, 0.886, 0.895, 0.845, 0.995, 1.18),
            (-0.93, 0.87, 0.885, 0.849, 1.06, 1.195),
            (-0.51, 0.853, 0.876, 0.852, 1.12, 1.198),
            (0.40, 0.853, 0.882, 0.85, 1.15, 1.208),
            (1.14, 0.868, 0.899, 0.863, 1.17, 1.218),
            (1.43, 0.887, 0.902, 0.861, 1.19, 1.222),
            (1.84, 0.874, 0.888, 0.847, 1.205, 1.229),
            (2.13, 0.852, 0.876, 0.83, 1.206, 1.232),
            (2.265, 0.809, 0.841, 0.793, 1.198, 1.224),
            (2.285, 0.755, 0.778, 0.755, 1.179, 1.205),
        ]
        stations = []
        for y, base, edge, shoulder, shoulder_z, top in dimensions:
            d = 0.02 if self.cross else 0
            base += d
            edge += d
            shoulder += d
            low = 0.33 if abs(y) < 1.94 else 0.37
            profile = [
                (0, low),
                (0.89 * base, low),
                (base, low + 0.10),
                (edge, 0.59),
                (edge - 0.012, 0.78),
                (shoulder, shoulder_z),
                (shoulder - 0.073, top - 0.017),
                (0, top),
            ]
            stations.append(
                (y, profile + [(-x, z) for x, z in reversed(profile[1:-1])])
            )
        obj = self.loft("Sculpted exterior", stations, self.body)
        self.box("Underbody", (0, 0.06, 0.27), (1.27, 3.91, 0.20), self.trim, 0.095)
        for side in (-1, 1):
            for axle in self.axles:
                bpy.ops.mesh.primitive_cylinder_add(
                    vertices=40,
                    radius=self.ground + 0.082,
                    depth=0.98,
                    end_fill_type="NGON",
                    location=(side * 0.86, axle, self.ground - 0.005),
                    rotation=(0, math.pi / 2, 0),
                )
                cut = bpy.context.object
                mod = obj.modifiers.new("Wheel opening", "BOOLEAN")
                mod.object = cut
                mod.operation = "DIFFERENCE"
                bpy.context.view_layer.objects.active = obj
                bpy.ops.object.modifier_apply(modifier=mod.name)
                bpy.data.objects.remove(cut, do_unlink=True)
                radius = self.ground + 0.097
                points = [
                    (
                        side * (self.width + 0.013),
                        axle + radius * math.cos(a),
                        self.ground + radius * math.sin(a),
                    )
                    for a in [i * math.pi / 18 for i in range(19)]
                ]
                if self.cross_2026:
                    outer = [
                        (
                            side * (self.width + 0.046 - 0.058 * abs(math.cos(a)) ** 3),
                            axle + (radius + 0.069) * math.cos(a),
                            self.ground + (radius + 0.062) * math.sin(a),
                        )
                        for a in [i * math.pi / 18 for i in range(19)]
                    ]
                    profile = [
                        (side * (self.width + 0.033), y, z) for _, y, z in points
                    ]
                    self.panel(
                        "Cross wheel arch molding",
                        profile + list(reversed(outer)),
                        self.trim,
                        0.024,
                    )
                elif self.cross:
                    self.strip("Wheel arch cladding", points, 0.025, self.trim)
                else:
                    self.strip("Wheel arch edge", points, 0.012, self.body)
        self.soften(obj, 0.014)

    def cabin(self):
        def outline(w, zlow, wtop, ztop):
            return [
                (0, zlow),
                (w, zlow),
                (w - 0.018, zlow + 0.085),
                (wtop + 0.044, ztop - 0.055),
                (wtop, ztop - 0.012),
                (0, ztop),
                (-wtop, ztop - 0.012),
                (-wtop - 0.044, ztop - 0.055),
                (-w + 0.018, zlow + 0.085),
                (-w, zlow),
            ]

        cabin = [
            (-0.98, 0.737, 1.155, 0.605, 1.20),
            (-0.88, 0.748, 1.168, 0.60, 1.237),
            (-0.42, 0.744, 1.176, 0.626, 1.655),
            (-0.23, 0.746, 1.178, 0.633, 1.718),
            (0.28, 0.743, 1.184, 0.64, 1.737),
            (1.15, 0.752, 1.193, 0.65, 1.735),
            (1.75, 0.743, 1.200, 0.636, 1.710),
            (1.99, 0.715, 1.204, 0.606, 1.668),
            (2.095, 0.707, 1.203, 0.593, 1.614),
            (2.20, 0.696, 1.195, 0.589, 1.533),
        ]
        if self.cross_2026:
            cabin = [
                (-1.09, 0.72, 1.151, 0.62, 1.193),
                (-0.95, 0.738, 1.165, 0.61, 1.217),
                (-0.46, 0.746, 1.175, 0.631, 1.489),
                (-0.065, 0.750, 1.184, 0.640, 1.671),
                (0.205, 0.750, 1.186, 0.648, 1.705),
                (1.08, 0.751, 1.195, 0.652, 1.712),
                (1.70, 0.735, 1.206, 0.633, 1.683),
                (1.96, 0.704, 1.218, 0.597, 1.625),
                (2.095, 0.691, 1.211, 0.584, 1.52),
                (2.165, 0.686, 1.205, 0.579, 1.382),
            ]
        shell = self.loft(
            "Glazed passenger cabin",
            [(y, outline(w, z, roof_w, roof_z)) for y, w, z, roof_w, roof_z in cabin],
            self.glass,
        )
        roof_index = len(shell.data.materials)
        shell.data.materials.append(self.roof)
        shell.data.materials.append(self.pillar)
        for i in range(len(cabin) - 1):
            for col in (3, 4, 5, 6):
                index = 1 + i * 10 + col
                if (3 if self.cross_2026 else 1) <= i <= 6:
                    shell.data.polygons[index].material_index = roof_index
        shell.data.polygons[-1].material_index = roof_index + 1
        # A slanted screen gives the separate windshield and hatch relative to the tall side glass.
        self.panel(
            "Rear hatch glass",
            [
                (-0.687, 2.213, 1.220),
                (0.687, 2.213, 1.220),
                (0.579, 1.989, 1.637),
                (-0.579, 1.989, 1.637),
            ],
            self.glass,
            0.008,
        )
        for side in (-1, 1):
            if self.cross_2026:
                self.cross_window(side)
                continue
            self.strip(
                "Bright window belt",
                [
                    (side * 0.754, -0.89, 1.186),
                    (side * 0.757, 0.15, 1.193),
                    (side * 0.763, 1.25, 1.213),
                    (side * 0.723, 1.95, 1.235),
                    (side * 0.707, 2.17, 1.258),
                ],
                0.012,
                self.silver,
            )
            self.strip(
                "A pillar",
                [
                    (side * 0.759, -0.88, 1.195),
                    (side * 0.695, -0.59, 1.470),
                    (side * 0.638, -0.34, 1.681),
                ],
                0.027,
                self.roof,
            )
            for y, tilt in ((0.16, -0.035), (0.92, -0.064), (1.67, 0.147)):
                self.strip(
                    "Side window pillar",
                    [
                        (side * 0.758, y, 1.204),
                        (side * 0.696, y + tilt, 1.599),
                        (side * 0.65, y + tilt, 1.693),
                    ],
                    0.026,
                    self.pillar,
                )
            if self.cross:
                self.strip(
                    "Roof rails",
                    [
                        (side * 0.49, -0.10, 1.712),
                        (side * 0.49, 0.10, 1.775),
                        (side * 0.49, 1.57, 1.770),
                        (side * 0.48, 1.85, 1.700),
                    ],
                    0.027,
                    self.pillar,
                )
                self.strip(
                    "Roof rail bright inset",
                    [(side * 0.49, 0.17, 1.788), (side * 0.49, 1.47, 1.783)],
                    0.013,
                    self.silver,
                )
        self.box(
            "Rear spoiler",
            (0, 1.995, 1.638) if self.cross_2026 else (0, 2.006, 1.653),
            (1.332, 0.301, 0.072),
            self.pillar if self.cross_2026 else self.roof,
            0.032,
        )
        self.box(
            "High brake lamp", (0, 2.162, 1.645), (0.42, 0.012, 0.031), self.red, 0.009
        )
        self.strip(
            "Hatch wiper",
            [(-0.32, 2.177, 1.281), (0.26, 2.164, 1.31), (0.41, 2.169, 1.30)],
            0.012,
            self.pillar,
        )
        if self.cross_2026:
            fin = [
                (x, y, z)
                for x in (-0.034, 0.034)
                for y, z in [
                    (1.37, 1.706),
                    (1.54, 1.702),
                    (1.506, 1.789),
                    (1.47, 1.794),
                ]
            ]
            self.soften(
                self.mesh(
                    "Shark fin",
                    fin,
                    [
                        (0, 1, 2, 3),
                        (7, 6, 5, 4),
                        (0, 4, 5, 1),
                        (1, 5, 6, 2),
                        (2, 6, 7, 3),
                        (3, 7, 4, 0),
                    ],
                    self.pillar,
                ),
                0.011,
            )
        else:
            self.box(
                "Antenna housing",
                (0, 1.44, 1.762),
                (0.067, 0.16, 0.079),
                self.roof,
                0.026,
            )

    def cross_window(self, side):
        def points(profile):
            return [(side * x, y, z) for x, y, z in profile]

        belt = [
            (0.739, -0.946, 1.194),
            (0.763, -0.525, 1.218),
            (0.767, 0.54, 1.223),
            (0.768, 1.47, 1.231),
            (0.748, 1.66, 1.268),
            (0.719, 1.82, 1.405),
            (0.680, 1.96, 1.498),
        ]
        self.strip("Rising bright window surround", points(belt), 0.010, self.rim)
        self.panel(
            "Rear quarter window kick-up",
            points(
                [
                    (0.768, 1.47, 1.213),
                    (0.749, 1.65, 1.262),
                    (0.721, 1.83, 1.415),
                    (0.683, 1.99, 1.493),
                    (0.688, 2.075, 1.247),
                    (0.753, 1.67, 1.207),
                ]
            ),
            self.pillar,
            0.020,
        )
        for y, top in ((0.20, 0.28), (1.17, 1.32)):
            self.panel(
                "Window pillar",
                points(
                    [
                        (0.768, y - 0.035, 1.206),
                        (0.768, y + 0.036, 1.208),
                        (0.691, top + 0.042, 1.664),
                        (0.691, top - 0.035, 1.667),
                    ]
                ),
                self.pillar,
                0.015,
            )
        self.strip(
            "Raked windshield pillar",
            points(
                [(0.748, -0.967, 1.204), (0.700, -0.478, 1.491), (0.645, -0.066, 1.673)]
            ),
            0.025,
            self.body,
        )
        self.strip(
            "Matte roof rails",
            points(
                [
                    (0.482, 0.016, 1.677),
                    (0.491, 0.20, 1.746),
                    (0.498, 1.55, 1.741),
                    (0.487, 1.78, 1.686),
                ]
            ),
            0.034,
            self.pillar,
        )

    def wheel_band(self, center, side, name, rings, mat, segments=40):
        x, y, z = center
        vertices = [
            (
                x + side * axial,
                y + radius * math.cos(i * math.tau / segments),
                z + radius * math.sin(i * math.tau / segments),
            )
            for axial, radius in rings
            for i in range(segments)
        ]
        faces = []
        for row in range(len(rings) - 1):
            for i in range(segments):
                j = row * segments + i
                nxt = row * segments + (i + 1) % segments
                face = (j, nxt, nxt + segments, j + segments)
                faces.append(tuple(reversed(face)) if side < 0 else face)
        return self.mesh(name, vertices, faces, mat, True)

    def wheels(self):
        r = self.ground
        for side in (-1, 1):
            for axle in self.axles:
                center = (side * 0.766, axle, r)
                self.wheel_band(
                    center,
                    side,
                    "Tire",
                    [
                        (ax, r * rr)
                        for ax, rr in [
                            (-0.104, 0.67),
                            (-0.116, 0.85),
                            (-0.080, 0.985),
                            (-0.045, 1),
                            (0.069, 1),
                            (0.107, 0.982),
                            (0.128, 0.90),
                            (0.129, 0.73),
                            (0.10, 0.67),
                            (-0.104, 0.67),
                        ]
                    ],
                    self.rubber,
                )
                self.wheel_band(
                    center,
                    side,
                    "Alloy wheel",
                    [
                        (-0.04, r * 0.69),
                        (0.106, r * 0.69),
                        (0.132, r * 0.64),
                        (0.131, r * 0.58),
                        (0.065, r * 0.54),
                    ],
                    self.rim,
                )
                self.wheel_band(
                    center,
                    side,
                    "Brake disc",
                    [(0.062, 0.0), (0.064, r * 0.57), (0.056, r * 0.57), (0.051, 0.0)],
                    self.trim,
                )
                self.wheel_band(
                    center,
                    side,
                    "Hub",
                    [(0.141, 0), (0.141, 0.067), (0.120, 0.076)],
                    self.silver,
                    24,
                )
                x, y, z = center
                for i in range(5):
                    a = i * math.tau / 5

                    def spoke(radius, angle, depth):
                        return (
                            x + side * depth,
                            y + radius * math.cos(angle),
                            z + radius * math.sin(angle),
                        )

                    path = [
                        spoke(0.050, a - 0.22, 0.139),
                        spoke(r * 0.62, a - 0.16, 0.119),
                        spoke(r * 0.62, a + 0.015, 0.121),
                        spoke(0.104, a + 0.155, 0.143),
                        spoke(r * 0.61, a + 0.146, 0.122),
                        spoke(r * 0.61, a + 0.247, 0.121),
                        spoke(0.053, a + 0.34, 0.139),
                    ]
                    self.panel("Machined split spoke", path, self.silver, 0.014)
                for ring_x in (-0.056, -0.018, 0.020, 0.057):
                    self.wheel_band(
                        center,
                        side,
                        "Tread channel",
                        [(ring_x - 0.003, r * 1.0004), (ring_x + 0.003, r * 1.0004)],
                        self.tread,
                        36,
                    )

    def details(self, hybrid, aero):
        for side in (-1, 1):
            s = side

            def side_line(points):
                return [(s * x, y, z) for x, y, z in points]

            self.strip(
                "Side crease",
                side_line(
                    [
                        (0.878, -1.84, 0.936),
                        (0.898, -1.38, 0.937),
                        (0.901, -0.92, 0.895),
                        (0.891, 0.22, 0.956),
                        (0.898, 1.10, 1.012),
                        (0.88, 2.045, 1.046),
                    ]
                ),
                0.008,
                self.silver if self.cross and not self.cross_2026 else self.body,
            )
            for y in (-0.87, 0.23, 1.12):
                self.strip(
                    "Door shutline",
                    side_line(
                        [
                            (0.859, y, 1.147),
                            (0.884, y + 0.013, 1.022),
                            (0.897, y + 0.025, 0.759),
                            (0.875, y + 0.063, 0.462),
                        ]
                    ),
                    0.005,
                    self.trim,
                )
            self.panel(
                "Sill protector",
                side_line(
                    [
                        (0.875, -0.923, 0.485),
                        (0.884, 1.011, 0.488),
                        (0.884, 1.036, 0.367),
                        (0.856, -0.903, 0.354),
                    ]
                ),
                self.trim,
                0.021,
            )
            self.strip(
                "Side sill inlay",
                side_line(
                    [
                        (0.902, -0.879, 0.435),
                        (0.906, 0.89, 0.437),
                        (0.902, 1.027, 0.463),
                    ]
                ),
                0.015,
                self.silver if self.cross and not self.cross_2026 else self.body,
            )
            for y, z in ((-0.15, 1.083), (0.77, 1.11)):
                self.box(
                    "Flush door handle",
                    (s * 0.867, y, z),
                    (0.031, 0.177, 0.041),
                    self.roof if aero else self.body,
                    0.016,
                )
            self.box(
                "Mirror arm",
                (s * 0.814, -0.675, 1.274),
                (0.174, 0.078, 0.063),
                self.trim,
                0.022,
            )
            self.box(
                "Mirror cap",
                (s * 0.95, -0.716, 1.299),
                (0.233, 0.193, 0.113),
                self.roof,
                0.048,
                rotate=s * 0.14,
            )
            self.box(
                "Mirror glass",
                (s * 0.959, -0.614, 1.297),
                (0.156, 0.013, 0.077),
                self.silver,
                0.021,
                rotate=s * 0.14,
            )
            self.strip(
                "Mirror indicator",
                side_line(
                    [
                        (0.954, -0.804, 1.311),
                        (1.034, -0.786, 1.305),
                        (1.063, -0.743, 1.298),
                    ]
                ),
                0.007,
                self.dr,
            )
        if self.cross_2026:
            self.cross_front()
            self.cross_rear()
        else:
            self.front()
            self.rear(hybrid, aero)

    def cross_front(self):
        def face(name, profile, mat, depth=0):
            points = [
                (x, -2.299 + max(0, abs(x) - 0.53) * 0.35 - depth, z)
                for x, z in profile
            ]
            return self.panel(name, points, mat, 0.015)

        face(
            "Inset grille opening",
            [
                (-0.53, 0.995),
                (-0.48, 1.043),
                (0.48, 1.043),
                (0.53, 0.995),
                (0.536, 0.729),
                (-0.536, 0.729),
            ],
            self.pillar,
        )
        for row in range(4):
            z = 1.004 - row * 0.073
            for i in range(4):
                x = -0.395 + i * 0.252 + (0.055 if row % 2 else 0)
                w = 0.164 if i in (0, 3) else 0.191
                face(
                    "Grille accent segment",
                    [
                        (x - w / 2, z - 0.014),
                        (x - w / 2 - 0.023, z + 0.019),
                        (x + w / 2 + 0.023, z + 0.019),
                        (x + w / 2, z - 0.014),
                    ],
                    self.rim,
                    0.018,
                )
                face(
                    "Grille bright insert",
                    [
                        (x - w / 2 + 0.012, z - 0.008),
                        (x - w / 2 + 0.012, z + 0.003),
                        (x + w / 2 - 0.012, z + 0.003),
                        (x + w / 2 - 0.012, z - 0.008),
                    ],
                    self.silver,
                    0.023,
                )
        face(
            "Lower central intake",
            [(-0.414, 0.691), (0.414, 0.691), (0.397, 0.422), (-0.397, 0.422)],
            self.pillar,
            0.011,
        )
        for z in (0.465, 0.513, 0.558):
            self.strip(
                "Lower intake fin",
                [(-0.38, -2.316, z), (0, -2.333, z), (0.38, -2.316, z)],
                0.009,
                self.trim,
            )
        face(
            "Registration plate",
            [(-0.206, 0.670), (0.206, 0.670), (0.206, 0.554), (-0.206, 0.554)],
            self.trim,
            0.040,
        )
        for side in (-1, 1):

            def fit(profile):
                return [(side * x, z) for x, z in profile]

            face(
                "Full-width upper lamp recess",
                fit([(0.531, 1.076), (0.852, 1.105), (0.847, 1.051), (0.611, 1.033)]),
                self.pillar,
                0.013,
            )
            face(
                "Upper daytime light",
                fit([(0.552, 1.064), (0.849, 1.087), (0.831, 1.067), (0.603, 1.046)]),
                self.dr,
                0.022,
            )
            face(
                "Inset lower headlamp housing",
                fit(
                    [
                        (0.585, 1.018),
                        (0.840, 1.041),
                        (0.895, 0.982),
                        (0.893, 0.825),
                        (0.832, 0.765),
                        (0.645, 0.777),
                        (0.589, 0.843),
                    ]
                ),
                self.pillar,
                0.019,
            )
            face(
                "Smoked L lamp lens",
                fit(
                    [
                        (0.617, 0.991),
                        (0.834, 1.012),
                        (0.842, 0.974),
                        (0.772, 0.955),
                        (0.766, 0.853),
                        (0.688, 0.839),
                        (0.678, 0.920),
                        (0.624, 0.921),
                    ]
                ),
                self.lens,
                0.024,
            )
            face(
                "Upper optical guide",
                fit([(0.633, 0.962), (0.823, 0.984), (0.821, 0.969), (0.634, 0.947)]),
                self.rim,
                0.031,
            )
            face(
                "Vertical guard outer",
                fit(
                    [
                        (0.445, 0.697),
                        (0.545, 0.725),
                        (0.628, 0.665),
                        (0.650, 0.501),
                        (0.592, 0.406),
                        (0.502, 0.420),
                        (0.450, 0.501),
                    ]
                ),
                self.rim,
                0.047,
            )
            face(
                "Vertical guard inset",
                fit(
                    [
                        (0.478, 0.652),
                        (0.567, 0.667),
                        (0.606, 0.625),
                        (0.612, 0.510),
                        (0.560, 0.455),
                        (0.501, 0.484),
                    ]
                ),
                self.trim,
                0.053,
            )
            face(
                "Recessed fog light",
                fit(
                    [
                        (0.667, 0.703),
                        (0.791, 0.728),
                        (0.842, 0.711),
                        (0.835, 0.628),
                        (0.690, 0.627),
                        (0.658, 0.655),
                    ]
                ),
                self.pillar,
                0.020,
            )
            face(
                "Fog light projector",
                fit([(0.689, 0.69), (0.734, 0.69), (0.735, 0.658), (0.688, 0.658)]),
                self.rim,
                0.027,
            )
        self.diamonds(-2.349, 0.992)

    def cross_rear(self):
        def face(name, profile, mat, depth=0):
            points = [
                (
                    x - math.copysign(max(0, z - 1.22) * 0.49, x)
                    if abs(x) > 0.60
                    else x,
                    2.29
                    + depth
                    - max(0, z - 1.19) * 0.86
                    - max(0, abs(x) - 0.67) * 0.49,
                    z,
                )
                for x, z in profile
            ]
            return self.panel(name, points, mat, 0.014)

        face(
            "Angular tailgate plate recess",
            [
                (-0.708, 0.979),
                (-0.457, 1.015),
                (-0.292, 1.105),
                (0.292, 1.105),
                (0.457, 1.015),
                (0.708, 0.979),
                (0.653, 0.902),
                (0.405, 0.914),
                (0.257, 1.027),
                (-0.257, 1.027),
                (-0.405, 0.914),
                (-0.653, 0.902),
            ],
            self.trim,
            0.015,
        )
        face(
            "Rear registration plate",
            [(-0.198, 1.045), (0.198, 1.045), (0.198, 0.930), (-0.198, 0.930)],
            self.pillar,
            0.036,
        )
        face(
            "Wide black rear bumper",
            [
                (-0.829, 0.803),
                (-0.693, 0.816),
                (0.693, 0.816),
                (0.829, 0.803),
                (0.852, 0.613),
                (0.787, 0.473),
                (0.538, 0.381),
                (-0.538, 0.381),
                (-0.787, 0.473),
                (-0.852, 0.613),
            ],
            self.trim,
            0.007,
        )
        face(
            "Central lower bumper",
            [
                (-0.495, 0.641),
                (0.495, 0.641),
                (0.506, 0.459),
                (0.366, 0.420),
                (-0.366, 0.420),
                (-0.506, 0.459),
            ],
            self.pillar,
            0.024,
        )
        self.strip(
            "Satin rear garnish",
            [
                (-0.617, 2.302, 0.665),
                (-0.397, 2.334, 0.635),
                (0.397, 2.334, 0.635),
                (0.617, 2.302, 0.665),
            ],
            0.025,
            self.rim,
        )
        for side in (-1, 1):

            def fit(profile):
                return [(side * x, z) for x, z in profile]

            face(
                "Rear bumper guard frame",
                fit(
                    [
                        (0.517, 0.637),
                        (0.72, 0.656),
                        (0.796, 0.590),
                        (0.776, 0.482),
                        (0.695, 0.432),
                        (0.499, 0.451),
                        (0.484, 0.532),
                    ]
                ),
                self.rim,
                0.036,
            )
            face(
                "Textured guard insert",
                fit(
                    [
                        (0.542, 0.605),
                        (0.711, 0.617),
                        (0.751, 0.563),
                        (0.73, 0.486),
                        (0.676, 0.466),
                        (0.523, 0.48),
                    ]
                ),
                self.pillar,
                0.044,
            )
            face(
                "Guard reflector",
                fit([(0.551, 0.525), (0.703, 0.54), (0.710, 0.512), (0.553, 0.494)]),
                self.reflector,
                0.052,
            )
            cover = [
                (0.755, 1.463),
                (0.703, 1.426),
                (0.690, 1.258),
                (0.465, 1.242),
                (0.373, 1.212),
                (0.455, 1.124),
                (0.665, 1.116),
                (0.790, 1.101),
                (0.861, 1.139),
                (0.805, 1.24),
            ]
            face("Smoked-clear rear lamp outer", fit(cover), self.pillar, 0.025)
            face(
                "Clear lens shield",
                fit(
                    [
                        (0.749, 1.428),
                        (0.716, 1.396),
                        (0.703, 1.237),
                        (0.777, 1.157),
                        (0.823, 1.149),
                        (0.785, 1.236),
                    ]
                ),
                self.rim,
                0.036,
            )
            face(
                "Inner rear light lens",
                fit(
                    [
                        (0.405, 1.2),
                        (0.682, 1.228),
                        (0.723, 1.186),
                        (0.741, 1.151),
                        (0.477, 1.155),
                    ]
                ),
                self.lens,
                0.037,
            )
            face(
                "Thin red running signature",
                fit(
                    [
                        (0.453, 1.174),
                        (0.694, 1.175),
                        (0.737, 1.161),
                        (0.791, 1.157),
                        (0.789, 1.145),
                        (0.696, 1.146),
                        (0.485, 1.154),
                    ]
                ),
                self.red,
                0.050,
            )
            for i in range(6):
                x = 0.503 + i * 0.041
                face(
                    "Rear lens optical facet",
                    fit(
                        [(x, 1.182), (x + 0.022, 1.182), (x + 0.022, 1.197), (x, 1.197)]
                    ),
                    self.rim,
                    0.047,
                )
        self.box(
            "HEV emblem", (0.598, 2.321, 0.991), (0.116, 0.014, 0.024), self.blue, 0.005
        )
        self.box(
            "HEV emblem bright inset",
            (0.612, 2.331, 0.991),
            (0.078, 0.012, 0.009),
            self.silver,
            0.003,
        )
        self.diamonds(2.324, 1.185)

    def front(self):
        y = -2.291

        def panel(name, path, mat, offset=0):
            self.panel(
                name,
                [(x, y - offset + max(0, abs(x) - 0.70) * 0.35, z) for x, z in path],
                mat,
            )

        shield = [
            (-0.72, 1.011),
            (-0.514, 1.058),
            (0.514, 1.058),
            (0.72, 1.011),
            (0.529, 0.609),
            (0.306, 0.554),
            (-0.306, 0.554),
            (-0.529, 0.609),
        ]
        panel("Dynamic Shield fascia", shield, self.pillar)
        panel(
            "Lower front intake",
            [(-0.473, 0.579), (0.473, 0.579), (0.378, 0.423), (-0.378, 0.423)],
            self.trim,
            0.009,
        )
        panel(
            "Lower skid plate",
            [
                (-0.549, 0.459),
                (-0.386, 0.400),
                (0.386, 0.400),
                (0.549, 0.459),
                (0.496, 0.379),
                (-0.496, 0.379),
            ],
            self.silver if self.cross else self.trim,
            0.018,
        )
        for z, width in (
            (1.008, 0.52),
            (0.961, 0.48),
            (0.911, 0.466),
            (0.856, 0.437),
            (0.806, 0.409),
            (0.545, 0.323),
            (0.504, 0.318),
        ):
            self.strip(
                "Front grille bar",
                [
                    (-width, y - 0.014, z),
                    (0, y - 0.049, z - 0.019),
                    (width, y - 0.014, z),
                ],
                0.011,
                self.rim,
            )
        panel(
            "Front registration plate",
            [(-0.19, 0.705), (0.19, 0.705), (0.19, 0.607), (-0.19, 0.607)],
            self.trim,
            0.032,
        )
        for s in (-1, 1):

            def side(path):
                return [(s * x, z) for x, z in path]

            guide = [(0.53, 1.060), (0.795, 1.066), (0.829, 1.012), (0.605, 0.996)]
            panel("Split daytime lamp housing", side(guide), self.pillar, 0.007)
            panel(
                "White daytime running lamps",
                side([(0.56, 1.044), (0.788, 1.05), (0.806, 1.022), (0.614, 1.015)]),
                self.dr,
                0.016,
            )
            housing = [
                (0.629, 0.988),
                (0.833, 0.994),
                (0.838, 0.798),
                (0.769, 0.765),
                (0.651, 0.805),
            ]
            if self.early:
                housing = [
                    (0.638, 0.970),
                    (0.817, 0.981),
                    (0.847, 0.794),
                    (0.795, 0.728),
                    (0.688, 0.77),
                ]
            panel("Main lamp housing", side(housing), self.pillar, 0.01)
            panel(
                "Main lamp lenses",
                side(
                    [
                        (0.664, 0.968),
                        (0.81, 0.976),
                        (0.815, 0.932),
                        (0.743, 0.918),
                        (0.744, 0.833),
                        (0.691, 0.834),
                        (0.687, 0.915),
                    ]
                ),
                self.dr,
                0.025,
            )
            self.strip(
                "Shield garnish",
                [
                    (s * 0.550, y - 0.027, 1.047),
                    (s * 0.674, y - 0.04, 0.958),
                    (s * 0.582, y - 0.06, 0.820),
                    (s * 0.507, y - 0.053, 0.686),
                    (s * 0.603, y - 0.024, 0.611),
                ],
                0.024,
                self.silver if self.early else self.rim,
            )
            panel(
                "Lower fog inlet",
                side(
                    [
                        (0.601, 0.701),
                        (0.781, 0.731),
                        (0.807, 0.589),
                        (0.688, 0.562),
                        (0.609, 0.607),
                    ]
                ),
                self.trim,
                0.011,
            )
            self.box(
                "Fog light",
                (s * 0.704, y - 0.021, 0.641),
                (0.065, 0.018, 0.057),
                self.dr,
                0.013,
            )
        self.diamonds(y - 0.065, 0.920)

    def diamonds(self, y, z):
        for x, dz, angle in (
            (0, 0.019, 0),
            (-0.027, -0.015, math.tau / 3),
            (0.027, -0.015, -math.tau / 3),
        ):
            points = []
            for dx, h in [(0, 0.029), (0.013, 0), (0, -0.026), (-0.013, 0)]:
                points.append(
                    (
                        x + dx * math.cos(angle) - h * math.sin(angle),
                        z + dz + dx * math.sin(angle) + h * math.cos(angle),
                    )
                )
            self.end_panel("Three-diamond emblem", points, y, self.silver, 0.003)

    def rear(self, hybrid, aero):
        y = 2.289

        def panel(name, path, mat, offset=0):
            return self.end_panel(name, path, y + offset, mat)

        panel(
            "Rear hatch recess",
            [
                (-0.72, 1.202),
                (0.72, 1.202),
                (0.65, 1.084),
                (0.428, 0.916),
                (0.324, 0.833),
                (-0.324, 0.833),
                (-0.428, 0.916),
                (-0.65, 1.084),
            ],
            self.roof,
            0.001,
        )
        panel(
            "Tailgate registration surround",
            [(-0.38, 1.017), (0.38, 1.017), (0.315, 0.899), (-0.315, 0.899)],
            self.trim,
            0.012,
        )
        panel(
            "Rear blank plate",
            [(-0.188, 1.001), (0.188, 1.001), (0.188, 0.911), (-0.188, 0.911)],
            self.pillar,
            0.023,
        )
        self.strip(
            "Tailgate crease",
            [
                (-0.68, y + 0.005, 0.776),
                (0, y + 0.010, 0.789),
                (0.68, y + 0.005, 0.776),
            ],
            0.009,
            self.body,
        )
        panel(
            "Rear bumper cladding",
            [
                (-0.819, 0.698),
                (-0.689, 0.727),
                (0.689, 0.727),
                (0.819, 0.698),
                (0.789, 0.441),
                (0.648, 0.371),
                (-0.648, 0.371),
                (-0.789, 0.441),
            ],
            self.trim,
            0.007,
        )
        if self.cross or aero:
            panel(
                "Rear vertical guard",
                [
                    (-0.756, 0.645),
                    (-0.56, 0.627),
                    (0.56, 0.627),
                    (0.756, 0.645),
                    (0.713, 0.473),
                    (0.573, 0.447),
                    (0.509, 0.499),
                    (-0.509, 0.499),
                    (-0.573, 0.447),
                    (-0.713, 0.473),
                ],
                self.silver if self.cross else self.rim,
                0.016,
            )
        panel(
            "Rear diffuser",
            [
                (-0.644, 0.468),
                (-0.493, 0.414),
                (0.493, 0.414),
                (0.644, 0.468),
                (0.54, 0.368),
                (-0.54, 0.368),
            ],
            self.pillar,
            0.017,
        )
        for s in (-1, 1):

            def side(path):
                return [(s * x, z) for x, z in path]

            if self.early:
                lens = [
                    (0.823, 1.479),
                    (0.781, 1.487),
                    (0.748, 1.301),
                    (0.696, 1.184),
                    (0.455, 1.158),
                    (0.414, 1.094),
                    (0.772, 1.104),
                    (0.839, 1.155),
                ]
                red = [
                    (0.813, 1.451),
                    (0.790, 1.434),
                    (0.755, 1.273),
                    (0.711, 1.164),
                    (0.477, 1.127),
                    (0.454, 1.104),
                    (0.753, 1.125),
                    (0.825, 1.157),
                ]
            else:
                lens = [
                    (0.841, 1.295),
                    (0.774, 1.309),
                    (0.742, 1.209),
                    (0.482, 1.184),
                    (0.377, 1.136),
                    (0.524, 1.094),
                    (0.714, 1.109),
                    (0.790, 1.045),
                    (0.852, 1.092),
                ]
                red = [
                    (0.826, 1.272),
                    (0.799, 1.278),
                    (0.776, 1.184),
                    (0.488, 1.150),
                    (0.444, 1.125),
                    (0.714, 1.136),
                    (0.796, 1.093),
                    (0.825, 1.114),
                ]

            def rear_lamp(name, path, mat, offset):
                points = []
                for x, z in path:
                    rise = max(0, z - 1.18)
                    points.append(
                        (
                            s * (x - rise * 0.61),
                            y + offset - rise * 1.22 - max(0, x - 0.76) * 0.38,
                            z,
                        )
                    )
                return self.panel(name, points, mat, 0.015)

            rear_lamp("Smoked rear lens shell", lens, self.lens, 0.020)
            rear_lamp("LED rear light signature", red, self.red, 0.033)
            rear_lamp(
                "Reverse light inset",
                [(0.782, 1.139), (0.817, 1.137), (0.815, 1.112), (0.796, 1.11)],
                self.dr,
                0.039,
            )
            panel(
                "Bumper reflector",
                side([(0.588, 0.554), (0.743, 0.574), (0.731, 0.536), (0.616, 0.522)]),
                self.reflector,
                0.027,
            )
            self.strip(
                "Rear bumper edge",
                [
                    (s * 0.81, y - 0.022, 0.690),
                    (s * 0.797, y + 0.006, 0.54),
                    (s * 0.737, y + 0.012, 0.457),
                ],
                0.016,
                self.rim,
            )
        if hybrid:
            self.box(
                "Hybrid badge",
                (0.619, y + 0.023, 0.914),
                (0.106, 0.013, 0.024),
                self.blue,
                0.004,
            )
            self.box(
                "Hybrid badge bright line",
                (0.619, y + 0.032, 0.919),
                (0.071, 0.008, 0.007),
                self.silver,
                0.002,
            )
        self.diamonds(y + 0.03, 1.114)


def light(scene, name, direction, power, rgb, softness):
    data = bpy.data.lights.new(name, "SUN")
    data.energy = power
    data.color = rgb
    data.angle = softness
    obj = bpy.data.objects.new(name, data)
    scene.collection.objects.link(obj)
    obj.rotation_euler = Vector(direction).to_track_quat("-Z", "Y").to_euler()
    return obj


def setup_camera(scene):
    data = bpy.data.cameras.new("Car camera")
    data.type = "ORTHO"
    data.clip_end = 180
    camera = bpy.data.objects.new("Car camera", data)
    scene.collection.objects.link(camera)
    scene.camera = camera
    return camera


def configure_render(scene):
    scene.render.engine = "BLENDER_EEVEE"
    scene.render.film_transparent = True
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"
    scene.render.resolution_percentage = 100
    scene.view_settings.view_transform = "AgX"
    scene.world = bpy.data.worlds.new("Studio surroundings")
    scene.world.use_nodes = True
    bg = next(node for node in scene.world.node_tree.nodes if node.type == "BACKGROUND")
    bg.inputs["Color"].default_value = (0.29, 0.34, 0.41, 1)
    bg.inputs["Strength"].default_value = 0.43
    light(scene, "Broad softbox", (-0.5, -0.32, -1), 2.65, (1, 0.93, 0.85), 0.6)
    light(scene, "Rear fill", (0.34, -0.81, -0.4), 1.38, (0.82, 0.91, 1), 0.56)
    light(scene, "Front fill", (-0.36, 0.81, -0.38), 1.65, (0.96, 0.95, 1), 0.5)
    light(scene, "Side bounce", (0.92, 0.10, -0.24), 0.75, (0.82, 0.91, 1), 0.62)


def export_mesh(car, path):
    bpy.context.view_layer.update()
    graph = bpy.context.evaluated_depsgraph_get()
    data = bytearray()
    count = 0
    record = struct.Struct("<11f")
    for obj in car.collection.objects:
        evaluated = obj.evaluated_get(graph)
        mesh = evaluated.to_mesh()
        if mesh is None:
            continue
        try:
            mesh.calc_loop_triangles()
            transform = evaluated.matrix_world
            normals = transform.to_3x3().inverted().transposed()
            for tri in mesh.loop_triangles:
                surface = mesh.materials[tri.material_index]["export"]
                for vert, loop in zip(tri.vertices, tri.loops):
                    p = transform @ mesh.vertices[vert].co
                    n = (normals @ mesh.corner_normals[loop].vector).normalized()
                    data.extend(record.pack(*p, *n, *surface))
                    count += 1
        finally:
            evaluated.to_mesh_clear()
    with path.open("wb") as output:
        with gzip.GzipFile(
            filename="", fileobj=output, mode="wb", compresslevel=6, mtime=0
        ) as stream:
            stream.write(struct.pack("<4sI", EXPORT_MAGIC, count))
            stream.write(data)


def render_atlas(scene, camera, car, directory):
    tile_height = 3.12
    tile_width = tile_height * CELL_W / CELL_H
    camera.rotation_euler = Vector((0, -1, -0.157)).to_track_quat("-Z", "Y").to_euler()
    axes = camera.rotation_euler.to_matrix()
    right, up, back = (axes @ Vector(v) for v in [(1, 0, 0), (0, 1, 0), (0, 0, 1)])
    camera.location = back * 17
    camera.data.ortho_scale = tile_width * COLS
    scene.render.resolution_x = CELL_W * COLS
    scene.render.resolution_y = CELL_H * ROWS
    for i, angle in enumerate(ROAD_ANGLES):
        obj = bpy.data.objects.new(f"Road angle {angle:g}°", None)
        obj.instance_type = "COLLECTION"
        obj.instance_collection = car.collection
        scene.collection.objects.link(obj)
        obj.rotation_euler.z = math.radians(angle)
        axle = obj.rotation_euler.to_matrix() @ Vector((0, 0.48, 0))
        obj.location = (
            right * ((i % COLS - (COLS - 1) / 2) * tile_width)
            + up * (((ROWS - 1) / 2 - i // COLS - 0.30) * tile_height)
            - axle
        )
    scene.collection.children.unlink(car.collection)
    basename = f"xpander_{car.name}"
    scene.render.filepath = str(directory / f"{basename}-turn.png")
    bpy.ops.render.render(write_still=True)

    # A second pass keeps only the rear LEDs for the road renderer's additive brake light.
    scene.view_settings.view_transform = "Standard"
    for mat in bpy.data.materials:
        if "export" not in mat:
            continue
        lit = mat == car.red
        nodes = mat.node_tree.nodes
        nodes.clear()
        emission = nodes.new("ShaderNodeEmission")
        emission.inputs["Color"].default_value = (
            (1, 0.022, 0.012, 1) if lit else (0, 0, 0, 1)
        )
        emission.inputs["Strength"].default_value = 1
        out = nodes.new("ShaderNodeOutputMaterial")
        mat.node_tree.links.new(emission.outputs[0], out.inputs["Surface"])
    scene.render.filepath = str(directory / f"{basename}-brake.png")
    bpy.ops.render.render(write_still=True)


def build(name, directory):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    car = Car(name, MODELS[name])
    configure_render(scene)
    camera = setup_camera(scene)
    stem = f"xpander_{name}"
    export_mesh(car, directory / f"{stem}.mesh.gz")
    camera.location = (4.9, -6.4, 3.2)
    camera.rotation_euler = (
        (Vector((0, 0, 0.82)) - camera.location).to_track_quat("-Z", "Y").to_euler()
    )
    camera.data.ortho_scale = 5.75
    scene.render.resolution_x = 1050
    scene.render.resolution_y = 650
    if name == "cross-2026":
        for screen in bpy.data.screens:
            for area in screen.areas:
                if area.type == "VIEW_3D":
                    area.spaces.active.region_3d.view_distance = 7
                    area.spaces.active.region_3d.view_location = (0, 0, 0.85)
                    area.spaces.active.region_3d.view_rotation = (
                        camera.rotation_euler.to_quaternion()
                    )
        bpy.ops.wm.save_as_mainfile(filepath=str(directory / f"{stem}.blend"))
        scene.render.filepath = str(directory / f"{stem}-studio.png")
        bpy.ops.render.render(write_still=True)
    render_atlas(scene, camera, car, directory)


if __name__ == "__main__":
    args = sys.argv[sys.argv.index("--") + 1 :]
    output = Path(args[0]).resolve()
    output.mkdir(parents=True, exist_ok=True)
    for variant in args[1:] or MODELS:
        build(variant, output)
