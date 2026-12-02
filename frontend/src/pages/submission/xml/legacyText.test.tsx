import { render, screen } from '@testing-library/react';

import { legacyTextParts, renderLegacyText } from './legacyText';

const TOKEN =
  '%helpURL:/Index.htm#RESULTS\\Electronic_Submissions_Tech_Specs\\Error_Messages\\errormessage_316.htm:[316]%';

describe('legacyText', () => {
  it('turns <BR> and newlines into breaks', () => {
    const parts = legacyTextParts('a<BR>b<br/>c\nd');
    expect(parts.filter((p) => p.kind === 'break')).toHaveLength(3);
    expect(parts.filter((p) => p.kind === 'text').map((p) => p.text)).toEqual(['a', 'b', 'c', 'd']);
  });

  it('shows the label of a help token when no base URL is set', () => {
    expect(legacyTextParts(`${TOKEN} The action code can not be empty`)).toEqual([
      { kind: 'text', text: '[316]' },
      { kind: 'text', text: ' The action code can not be empty' },
    ]);
  });

  it('links a help token to an http(s) base only', () => {
    const [link] = legacyTextParts(TOKEN, 'https://help.example/results');
    expect(link).toMatchObject({ kind: 'link', text: '[316]' });
    expect(link.href).toContain('https://help.example/results/Index.htm#RESULTS');
    expect(legacyTextParts(TOKEN, 'javascript:alert(1)')[0]).toEqual({
      kind: 'text',
      text: '[316]',
    });
  });

  it('never renders markup from the text', () => {
    const { container } = render(
      <p>{renderLegacyText('<img src=x onerror=alert(1)> & <b>bold</b>')}</p>,
    );
    expect(container.querySelector('img')).toBeNull();
    expect(container.querySelector('b')).toBeNull();
    expect(screen.getByText(/<img src=x/)).toBeInTheDocument();
  });

  it('renders links that open in a new tab safely', () => {
    render(<p>{renderLegacyText(`x ${TOKEN}`, 'https://help.example')}</p>);
    const a = screen.getByRole('link', { name: '[316]' });
    expect(a).toHaveAttribute('target', '_blank');
    expect(a).toHaveAttribute('rel', 'noopener noreferrer');
  });
});
