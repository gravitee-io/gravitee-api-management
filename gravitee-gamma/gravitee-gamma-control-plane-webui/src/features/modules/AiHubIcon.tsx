/*
 * Copyright (C) 2026 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import { forwardRef, useId, type SVGProps } from 'react';

/*
 * AI Gateway's product icon, drawn like Graphene's product icons (`Gio*Icon`) until Graphene has one: each shape filled
 * with a gradient through the product colors, and a second set of stops for dark mode, which ends on white.
 * It can go once https://github.com/gravitee-io/gravitee-ui-graphene/issues/574 ships.
 *
 * A hub with things orbiting it: a filled hub, a ring, and two dots on the ring at upper right and lower left. The ring
 * stops short of each dot so that the dots read as separate shapes at 20px.
 */

interface GradientStop {
    readonly offset: string;
    readonly color: string;
}

const CENTER = 60;
const HUB_RADIUS = 21;
const RING_RADIUS = 43;
const RING_WIDTH = 9;
const DOT_RADIUS = 11;
const DOT_CLEARANCE = 5.5;
const DOT_OFFSET = RING_RADIUS * Math.SQRT1_2;
const DOTS = [
    { cx: CENTER + DOT_OFFSET, cy: CENTER - DOT_OFFSET },
    { cx: CENTER - DOT_OFFSET, cy: CENTER + DOT_OFFSET },
];

const LIGHT_STOPS: readonly GradientStop[] = [
    { offset: '0', color: '#410A00' },
    { offset: '0.5', color: '#F31013' },
    { offset: '1', color: '#FF8A00' },
];
const DARK_STOPS: readonly GradientStop[] = [
    { offset: '0', color: '#410A00' },
    { offset: '0.26', color: '#F31013' },
    { offset: '0.66', color: '#FF8A00' },
    { offset: '1', color: 'white' },
];

/** From lower left to upper right across a circle's bounding box, the same direction for every shape. */
function Gradient({
    id,
    cx,
    cy,
    r,
    stops,
}: {
    readonly id: string;
    readonly cx: number;
    readonly cy: number;
    readonly r: number;
    readonly stops: readonly GradientStop[];
}) {
    return (
        <linearGradient id={id} x1={cx - r} y1={cy + r} x2={cx + r} y2={cy - r} gradientUnits="userSpaceOnUse">
            {stops.map(stop => (
                <stop key={stop.offset} offset={stop.offset} stopColor={stop.color} />
            ))}
        </linearGradient>
    );
}

function Mark({ id, stops }: { readonly id: string; readonly stops: readonly GradientStop[] }) {
    const ringOuter = RING_RADIUS + RING_WIDTH / 2;
    return (
        <>
            <circle
                cx={CENTER}
                cy={CENTER}
                r={RING_RADIUS}
                stroke={`url(#${id}-ring)`}
                strokeWidth={RING_WIDTH}
                mask={`url(#${id}-gaps)`}
            />
            <circle cx={CENTER} cy={CENTER} r={HUB_RADIUS} fill={`url(#${id}-hub)`} />
            {DOTS.map((dot, index) => (
                <circle key={index} cx={dot.cx} cy={dot.cy} r={DOT_RADIUS} fill={`url(#${id}-dot${index})`} />
            ))}
            <defs>
                <mask id={`${id}-gaps`} maskUnits="userSpaceOnUse" x="0" y="0" width="120" height="120">
                    <circle cx={CENTER} cy={CENTER} r={ringOuter + 1} fill="white" />
                    {DOTS.map((dot, index) => (
                        <circle key={index} cx={dot.cx} cy={dot.cy} r={DOT_RADIUS + DOT_CLEARANCE} fill="black" />
                    ))}
                </mask>
                <Gradient id={`${id}-ring`} cx={CENTER} cy={CENTER} r={ringOuter} stops={stops} />
                <Gradient id={`${id}-hub`} cx={CENTER} cy={CENTER} r={HUB_RADIUS} stops={stops} />
                {DOTS.map((dot, index) => (
                    <Gradient key={index} id={`${id}-dot${index}`} cx={dot.cx} cy={dot.cy} r={DOT_RADIUS} stops={stops} />
                ))}
            </defs>
        </>
    );
}

export const AiHubIcon = forwardRef<SVGSVGElement, Omit<SVGProps<SVGSVGElement>, 'ref'>>((props, ref) => {
    const id = useId();
    return (
        <svg ref={ref} xmlns="http://www.w3.org/2000/svg" width={24} height={24} viewBox="10 10 100 100" fill="none" {...props}>
            <g className="dark:hidden">
                <Mark id={`${id}-l`} stops={LIGHT_STOPS} />
            </g>
            <g className="hidden dark:block">
                <Mark id={`${id}-d`} stops={DARK_STOPS} />
            </g>
        </svg>
    );
});
AiHubIcon.displayName = 'AiHubIcon';
