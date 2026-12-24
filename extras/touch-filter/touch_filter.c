#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#define MAX_SLOTS 10
#define DEFAULT_DEV "/dev/input/event2"
#define DEFAULT_DEAD_Y 205   /* Drop touches starting with Y < 205 (faulty strip: Y=80..192) */
#define SCREEN_W 720
#define SCREEN_H 1560

static volatile sig_atomic_t g_running = 1;

static void on_sig(int sig) {
    (void)sig;
    g_running = 0;
}

typedef struct {
    int raw_active;      /* Is this raw slot currently down? */
    int allowed;         /* Passed dead-zone filter? */
    int has_x;
    int has_y;
    int x;
    int y;
    int major;
    int minor;
    int pressure;
    int tracking_id;
    int pending_down;    /* Waiting for initial X/Y before deciding */
    int emit_active;     /* Currently emitted as down on uinput */
    int dirty;           /* Needs update in current SYN_REPORT */
    int emit_up;         /* Needs lift in current SYN_REPORT */
} slot_state_t;

static int emit(int fd, uint16_t type, uint16_t code, int32_t value) {
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = type;
    ev.code = code;
    ev.value = value;
    ssize_t n = write(fd, &ev, sizeof(ev));
    return (n == (ssize_t)sizeof(ev)) ? 0 : -1;
}

static void setup_abs(int ufd, int code, int min, int max, int res) {
    struct uinput_abs_setup abs_setup;
    memset(&abs_setup, 0, sizeof(abs_setup));
    abs_setup.code = code;
    abs_setup.absinfo.minimum = min;
    abs_setup.absinfo.maximum = max;
    abs_setup.absinfo.resolution = res;
    ioctl(ufd, UI_ABS_SETUP, &abs_setup);
}

static int create_uinput_device(void) {
    int ufd = open("/dev/uinput", O_WRONLY | O_NONBLOCK);
    if (ufd < 0) {
        perror("open /dev/uinput");
        return -1;
    }

    ioctl(ufd, UI_SET_EVBIT, EV_KEY);
    ioctl(ufd, UI_SET_KEYBIT, BTN_TOUCH);
    ioctl(ufd, UI_SET_KEYBIT, KEY_POWER);
    ioctl(ufd, UI_SET_KEYBIT, KEY_F4);

    ioctl(ufd, UI_SET_EVBIT, EV_ABS);
    ioctl(ufd, UI_SET_ABSBIT, ABS_MT_SLOT);
    ioctl(ufd, UI_SET_ABSBIT, ABS_MT_TRACKING_ID);
    ioctl(ufd, UI_SET_ABSBIT, ABS_MT_POSITION_X);
    ioctl(ufd, UI_SET_ABSBIT, ABS_MT_POSITION_Y);
    ioctl(ufd, UI_SET_ABSBIT, ABS_MT_TOUCH_MAJOR);
    ioctl(ufd, UI_SET_ABSBIT, ABS_MT_TOUCH_MINOR);
    ioctl(ufd, UI_SET_ABSBIT, ABS_MT_PRESSURE);

    ioctl(ufd, UI_SET_PROPBIT, INPUT_PROP_DIRECT);

    struct uinput_setup usetup;
    memset(&usetup, 0, sizeof(usetup));
    usetup.id.bustype = BUS_VIRTUAL;
    usetup.id.vendor = 0x0000;
    usetup.id.product = 0x9175;
    usetup.id.version = 0x0001;
    snprintf(usetup.name, UINPUT_MAX_NAME_SIZE, "mtk-tpd-filtered");

    if (ioctl(ufd, UI_DEV_SETUP, &usetup) < 0) {
        perror("UI_DEV_SETUP");
        close(ufd);
        return -1;
    }

    setup_abs(ufd, ABS_MT_SLOT, 0, MAX_SLOTS - 1, 0);
    setup_abs(ufd, ABS_MT_TRACKING_ID, 0, 65535, 0);
    setup_abs(ufd, ABS_MT_POSITION_X, 0, SCREEN_W, SCREEN_W);
    setup_abs(ufd, ABS_MT_POSITION_Y, 0, SCREEN_H, SCREEN_H);
    setup_abs(ufd, ABS_MT_TOUCH_MAJOR, 0, 100, 0);
    setup_abs(ufd, ABS_MT_TOUCH_MINOR, 0, 100, 0);
    setup_abs(ufd, ABS_MT_PRESSURE, 0, 255, 0);

    if (ioctl(ufd, UI_DEV_CREATE) < 0) {
        perror("UI_DEV_CREATE");
        close(ufd);
        return -1;
    }
    return ufd;
}

int main(int argc, char **argv) {
    const char *dev = (argc > 1) ? argv[1] : DEFAULT_DEV;
    int dead_y = (argc > 2) ? atoi(argv[2]) : DEFAULT_DEAD_Y;
    int dead_x_min = (argc > 3) ? atoi(argv[3]) : 0;
    int dead_x_max = (argc > 4) ? atoi(argv[4]) : SCREEN_W;

    signal(SIGINT, on_sig);
    signal(SIGTERM, on_sig);

    int rfd = open(dev, O_RDONLY);
    if (rfd < 0) {
        perror("open input device");
        return 1;
    }

    int ufd = create_uinput_device();
    if (ufd < 0) {
        close(rfd);
        return 2;
    }

    /* Give InputFlinger a moment to discover the new virtual touchscreen */
    usleep(300000);

    if (ioctl(rfd, EVIOCGRAB, 1) < 0) {
        perror("EVIOCGRAB");
        ioctl(ufd, UI_DEV_DESTROY);
        close(ufd);
        close(rfd);
        return 3;
    }

    fprintf(stdout, "touch_filter active: dev=%s dead_y<%d x=[%d..%d]\n",
            dev, dead_y, dead_x_min, dead_x_max);
    fflush(stdout);

    slot_state_t slots[MAX_SLOTS];
    memset(slots, 0, sizeof(slots));
    int cur_slot = 0;
    int emit_slot = -1;
    int any_down_emitted = 0;
    int next_tid = 1;
    unsigned long dropped_downs = 0;
    unsigned long allowed_downs = 0;
    int pending_keys = 0;

    struct input_event ev;
    while (g_running) {
        ssize_t n = read(rfd, &ev, sizeof(ev));
        if (n < 0) {
            if (errno == EINTR) continue;
            perror("read");
            break;
        }
        if (n != (ssize_t)sizeof(ev)) continue;

        if (ev.type == EV_ABS) {
            slot_state_t *s = &slots[cur_slot];
            switch (ev.code) {
            case ABS_MT_SLOT:
                if (ev.value >= 0 && ev.value < MAX_SLOTS) {
                    cur_slot = ev.value;
                }
                break;
            case ABS_MT_TRACKING_ID:
                if (ev.value == -1) {
                    s->raw_active = 0;
                    s->pending_down = 0;
                    s->allowed = 0;
                    s->has_x = 0;
                    s->has_y = 0;
                    if (s->emit_active) {
                        s->emit_up = 1;
                        s->dirty = 1;
                    }
                } else {
                    s->raw_active = 1;
                    s->pending_down = 1;
                    s->allowed = 0;
                    s->has_x = 0;
                    s->has_y = 0;
                    s->major = 10;
                    s->minor = 10;
                    s->pressure = 50;
                }
                break;
            case ABS_MT_POSITION_X:
                s->x = ev.value;
                s->has_x = 1;
                if (s->emit_active) s->dirty = 1;
                break;
            case ABS_MT_POSITION_Y:
                s->y = ev.value;
                s->has_y = 1;
                if (s->emit_active) s->dirty = 1;
                break;
            case ABS_MT_TOUCH_MAJOR:
                s->major = ev.value;
                if (s->emit_active) s->dirty = 1;
                break;
            case ABS_MT_TOUCH_MINOR:
                s->minor = ev.value;
                if (s->emit_active) s->dirty = 1;
                break;
            case ABS_MT_PRESSURE:
                s->pressure = ev.value;
                if (s->emit_active) s->dirty = 1;
                break;
            default:
                break;
            }
        } else if (ev.type == EV_KEY) {
            /* Forward non-touch keys (e.g. wakeup KEY_POWER / KEY_F4); BTN_TOUCH is synthesized cleanly */
            if (ev.code == KEY_POWER || ev.code == KEY_F4) {
                emit(ufd, EV_KEY, ev.code, ev.value);
                pending_keys = 1;
            }
        } else if (ev.type == EV_SYN && ev.code == SYN_REPORT) {
            int need_syn = pending_keys;
            pending_keys = 0;

            for (int i = 0; i < MAX_SLOTS; i++) {
                slot_state_t *s = &slots[i];

                if (s->pending_down && s->has_y) {
                    s->pending_down = 0;
                    int in_dead_zone = (s->y < dead_y) &&
                                       (!s->has_x || (s->x >= dead_x_min && s->x <= dead_x_max));
                    if (in_dead_zone) {
                        s->allowed = 0;
                        dropped_downs++;
                        if (dropped_downs <= 20 || (dropped_downs % 100) == 0) {
                            fprintf(stdout, "DROP #%lu slot=%d x=%d y=%d\n",
                                    dropped_downs, i, s->has_x ? s->x : -1, s->y);
                            fflush(stdout);
                        }
                    } else {
                        s->allowed = 1;
                        s->tracking_id = next_tid++;
                        if (next_tid > 60000) next_tid = 1;
                        s->emit_active = 1;
                        s->dirty = 1;
                        allowed_downs++;
                    }
                }

                if (!s->dirty && !s->emit_up) continue;

                if (emit_slot != i) {
                    emit(ufd, EV_ABS, ABS_MT_SLOT, i);
                    emit_slot = i;
                }

                if (s->emit_up) {
                    emit(ufd, EV_ABS, ABS_MT_TRACKING_ID, -1);
                    s->emit_up = 0;
                    s->emit_active = 0;
                    s->dirty = 0;
                    need_syn = 1;
                } else if (s->emit_active) {
                    emit(ufd, EV_ABS, ABS_MT_TRACKING_ID, s->tracking_id);
                    if (s->has_x) emit(ufd, EV_ABS, ABS_MT_POSITION_X, s->x);
                    if (s->has_y) emit(ufd, EV_ABS, ABS_MT_POSITION_Y, s->y);
                    emit(ufd, EV_ABS, ABS_MT_TOUCH_MAJOR, s->major);
                    emit(ufd, EV_ABS, ABS_MT_TOUCH_MINOR, s->minor);
                    emit(ufd, EV_ABS, ABS_MT_PRESSURE, s->pressure);
                    s->dirty = 0;
                    need_syn = 1;
                }
            }

            int now_down = 0;
            for (int i = 0; i < MAX_SLOTS; i++) {
                if (slots[i].emit_active) {
                    now_down = 1;
                    break;
                }
            }
            if (now_down != any_down_emitted) {
                emit(ufd, EV_KEY, BTN_TOUCH, now_down ? 1 : 0);
                any_down_emitted = now_down;
                need_syn = 1;
            }

            if (need_syn) {
                emit(ufd, EV_SYN, SYN_REPORT, 0);
            }
        }
    }

    fprintf(stdout, "touch_filter exiting: dropped=%lu allowed=%lu\n",
            dropped_downs, allowed_downs);
    fflush(stdout);

    ioctl(rfd, EVIOCGRAB, 0);
    ioctl(ufd, UI_DEV_DESTROY);
    close(ufd);
    close(rfd);
    return 0;
}
