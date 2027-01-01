const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

const page = fs.readFileSync('src/main/resources/static/sign_in.html', 'utf8');

test('sign-in only offers SMS and allows a retry after failed delivery', async () => {
    assert.doesNotMatch(page, /wechat|simScan|drawFakeQR|<canvas/i);
    const fields = {};
    for (const [, id] of page.matchAll(/id="([^"]+)"/g)) {
        fields[id] = { addEventListener(type, cb) { this[type] = cb; } };
    }
    const requests = [];
    vm.runInNewContext(page.match(/<script>([\s\S]*?)<\/script>/)[1], {
        document: { getElementById: id => fields[id] },
        location: { origin: 'https://localhost' },
        fetch: async url => { requests.push(url); throw new Error('Delivery failed'); },
    });
    fields.phone.value = '13800000000';
    await fields.sendCode.click();
    assert.deepEqual(requests, ['https://localhost/api/auth/sms/send']);
    assert.equal(fields.phoneErr.textContent, 'Delivery failed');
    assert.equal(fields.sendCode.disabled, false);
    assert.equal(typeof fields.phoneLogin.click, 'function');
});
